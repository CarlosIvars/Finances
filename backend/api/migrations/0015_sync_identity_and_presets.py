"""
- Asigna client_id a los movimientos que no lo tenían (los importados de Excel): sin él, la app
  móvil los guardaba todos bajo la misma clave y solo conservaba uno.
- El client_id pasa a ser único por usuario, no global.
- Elimina presets fiscales duplicados, que hacían fallar la pantalla de la Renta.
"""
import uuid

from django.db import migrations, models
from django.utils import timezone


def backfill_client_ids(apps, schema_editor):
    Transaction = apps.get_model('api', 'Transaction')
    pending = Transaction.objects.filter(models.Q(client_id__isnull=True) | models.Q(client_id=''))
    for pk in list(pending.values_list('pk', flat=True)):
        Transaction.objects.filter(pk=pk).update(
            client_id=f'srv_{uuid.uuid4().hex}', updated_at=timezone.now()
        )


def remove_duplicate_presets(apps, schema_editor):
    TaxFilterPreset = apps.get_model('api', 'TaxFilterPreset')
    seen = set()
    for preset in TaxFilterPreset.objects.order_by('-is_system_preset', 'id'):
        key = (preset.user_id, preset.name)
        if preset.user_id is not None and key in seen:
            if preset.is_system_preset:
                preset.delete()
            else:
                # Un preset propio nunca se borra: se renombra.
                preset.name = f'{preset.name[:130]} ({preset.pk})'
                preset.save(update_fields=['name'])
        seen.add(key)


class Migration(migrations.Migration):
    # PostgreSQL no permite cambiar datos y restricciones de una tabla en la misma transacción.
    atomic = False

    dependencies = [('api', '0014_auditlog_event_hash_auditlog_previous_hash')]

    operations = [
        migrations.AlterField(
            model_name='transaction',
            name='client_id',
            field=models.CharField(blank=True, db_index=True, max_length=64, null=True),
        ),
        migrations.RunPython(backfill_client_ids, migrations.RunPython.noop, atomic=True),
        migrations.RunPython(remove_duplicate_presets, migrations.RunPython.noop, atomic=True),
        migrations.AddConstraint(
            model_name='transaction',
            constraint=models.UniqueConstraint(fields=('user', 'client_id'), name='unique_client_id_per_user'),
        ),
        migrations.AddConstraint(
            model_name='taxfilterpreset',
            constraint=models.UniqueConstraint(fields=('user', 'name'), name='unique_tax_preset_per_user'),
        ),
        migrations.AlterModelOptions(name='transaction', options={'ordering': ['-date', '-id']}),
        migrations.AddIndex(
            model_name='transaction',
            index=models.Index(fields=['user', 'date'], name='api_tx_user_date_idx'),
        ),
        migrations.AddIndex(
            model_name='transaction',
            index=models.Index(fields=['user', 'updated_at'], name='api_tx_user_updated_idx'),
        ),
    ]
