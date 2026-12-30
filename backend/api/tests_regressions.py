"""
Regresiones del análisis de diciembre de 2026. El código de cada test (S1, M4, W6...) es el
del problema correspondiente en el informe.
"""
import io
import shutil
import tempfile
from datetime import date, datetime, timedelta, timezone as tz
from decimal import Decimal
from unittest.mock import patch

import pandas as pd
from django.contrib.auth.models import User
from django.core.cache import cache
from django.core.files.uploadedfile import SimpleUploadedFile
from django.test import SimpleTestCase, TestCase, override_settings
from rest_framework_simplejwt.tokens import AccessToken

from banking.models import BankConnection
from documents.models import Document

from .importer import parse_amount, parse_date
from .insights import LLMClient, fill_prompt, generate_insights_heuristic
from .models import (
    Account, Budget, Category, ClassificationRule, ImportBatch, TaxFilterPreset, Transaction, UserConsent, UserProfile,
)
from .services import contains_word, extract_keywords, find_category_by_learning
from .tax_service import ensure_system_presets

PDF = b'%PDF-1.4 datos privados'


class ApiCase(TestCase):
    def setUp(self):
        cache.clear()
        self.media = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.media, ignore_errors=True)
        override = override_settings(MEDIA_ROOT=self.media)
        override.enable()
        self.addCleanup(override.disable)

        self.user, self.other = self.register('ana'), self.register('luis')
        self.client.logout()
        self.client.force_login(self.user)
        self.account = self.user.accounts.get()

    def register(self, name):
        response = self.client.post('/api/register/', {
            'username': name, 'email': f'{name}@example.com', 'password': 'Prueba1234',
            'password_confirm': 'Prueba1234', 'accept_terms': True,
        }, content_type='application/json')
        self.assertEqual(response.status_code, 201, response.content)
        return User.objects.get(username=name)

    def cat(self, name, user=None):
        return (user or self.user).categories.get(name=name)

    def tx(self, amount, day='2026-12-10', description='Compra', category=None, kind=None, **extra):
        return Transaction.objects.create(
            user=self.user, account=self.account, date=day, description=description, amount=Decimal(str(amount)),
            type=kind or ('income' if amount > 0 else 'expense'), category=category, **extra,
        )

    def post(self, path, data=None):
        return self.client.post(f'/api/{path}', data or {}, content_type='application/json')

    def patch(self, path, data):
        return self.client.patch(f'/api/{path}', data, content_type='application/json')

    def upload(self, name, content):
        response = self.client.post('/api/imports/', {'file': SimpleUploadedFile(name, content)})
        if response.status_code != 201:
            return response
        return self.client.post(f"/api/imports/{response.json()['id']}/process_file/")

    @staticmethod
    def xlsx(rows):
        buffer = io.BytesIO()
        pd.DataFrame(rows).to_excel(buffer, index=False, header=False)
        return buffer.getvalue()


class SecurityTests(ApiCase):
    def upload_invoice(self):
        response = self.client.post('/api/documents/upload/', {'file': SimpleUploadedFile('factura.pdf', PDF)})
        self.assertEqual(response.status_code, 201)
        return response.json()

    def test_s3_documents_require_session_and_ownership(self):
        url = self.upload_invoice()['url']
        response = self.client.get(url)
        self.assertEqual(b''.join(response.streaming_content), PDF)
        self.assertEqual(response['X-Frame-Options'], 'SAMEORIGIN')
        self.client.force_login(self.other)
        self.assertEqual(self.client.get(url).status_code, 404)
        self.client.logout()
        self.assertEqual(self.client.get(url).status_code, 401)

    def test_s3_uploaded_files_are_not_public(self):
        self.upload_invoice()
        path = Document.objects.get().storage_path
        self.client.logout()
        self.assertEqual(self.client.get(f'/media/{path}').status_code, 404)

    def test_s4_deleting_the_account_deletes_the_files(self):
        self.upload_invoice()
        self.upload('extracto.csv', b'Fecha;Concepto;Importe\n01/12/2026;Cafe;-1,50\n')
        document = Document.objects.get()
        batch = ImportBatch.objects.get()
        storage = document.file.storage
        self.assertTrue(storage.exists(document.storage_path) and storage.exists(batch.file.name))
        self.assertEqual(self.client.delete('/api/user/data/').status_code, 200)
        self.assertFalse(storage.exists(document.storage_path) or storage.exists(batch.file.name))
        self.assertFalse(User.objects.filter(username='ana').exists())

    def test_s5_cannot_use_accounts_or_categories_of_others(self):
        foreign = self.cat('Ocio', self.other).id
        base = {'description': 'x', 'amount': -2, 'date': '2026-12-29', 'type': 'expense'}
        self.assertEqual(self.post('transactions/', {**base, 'account': self.other.accounts.get().id}).status_code, 400)
        self.assertEqual(self.post('transactions/', {**base, 'category': foreign}).status_code, 400)
        self.assertEqual(self.post('rules/', {'keyword': 'X', 'category': foreign}).status_code, 400)
        self.assertEqual(self.post('budgets/', {'category': foreign, 'amount': 5, 'month': '2026-12-01'}).status_code, 400)
        bulk = {'month': '2026-12-01', 'budgets': [{'category_id': foreign, 'amount': 5}]}
        self.assertEqual(self.post('budgets/bulk_save/', bulk).status_code, 400)
        self.assertFalse(Budget.objects.exists())

    def google_callback(self, email):
        session = self.client.session
        session.update({
            'oauth_login_state': 'st', 'oauth_login_nonce': 'n', 'oauth_login_verifier': 'v',
            'oauth_login_created_at': datetime.now().timestamp(), 'oauth_login_used': False,
        })
        session.save()
        payload = {'sub': 'google-1', 'email': email, 'name': 'Ana'}
        with patch('api.oauth_views.GoogleOAuthService.exchange_code', return_value={'id_token': 't'}), \
                patch('api.oauth_views.GoogleOAuthService.verify_id_token', return_value=payload):
            return self.client.get('/api/auth/google/callback/?code=c&state=st')

    def test_s6_google_does_not_take_over_unverified_local_accounts(self):
        self.client.logout()
        response = self.google_callback('ana@example.com')
        self.assertIn('auth_error=link_required', response.url)
        self.assertFalse(UserProfile.objects.filter(google_sub='google-1').exists())
        self.client.force_login(self.user)
        self.assertIn('login_success', self.google_callback('ana@example.com').url)
        self.assertEqual(UserProfile.objects.get(google_sub='google-1').user, self.user)

    def test_s10_statements_only_accept_spreadsheets(self):
        for name, content in (('x.html', b'<script>'), ('x.xlsx', b'<script>'), ('x.pdf', PDF)):
            self.assertEqual(self.upload(name, content).status_code, 400, name)
        self.assertFalse(ImportBatch.objects.exists())

    def test_invalid_document_is_a_400_not_a_500(self):
        response = self.client.post('/api/documents/upload/', {'file': SimpleUploadedFile('foto.heic', b'x')})
        self.assertEqual(response.status_code, 400)

    def test_s11_ai_is_rate_limited(self):
        codes = [self.post('alerts/generate_insights/').status_code for _ in range(11)]
        self.assertEqual(codes[-1], 429)
        self.assertNotIn(429, codes[:10])

    def test_login_is_rate_limited_and_header_cannot_bypass_it(self):
        self.client.logout()
        cache.clear()
        codes = [
            self.client.post(
                '/api/auth/login/', {'username': 'ana', 'password': 'mala'}, content_type='application/json',
                HTTP_X_FORWARDED_FOR=f'10.0.0.{i}',
            ).status_code for i in range(11)
        ]
        self.assertEqual(codes, [401] * 10 + [429])

    def test_w8_register_opens_a_session_and_expired_tokens_answer_401(self):
        self.client.logout()
        self.register('eva')
        self.assertTrue(self.client.get('/api/auth/me/').json()['authenticated'])
        self.client.logout()
        token = AccessToken.for_user(self.user)
        token.set_exp(lifetime=timedelta(seconds=-1))
        self.assertEqual(self.client.get('/api/transactions/', HTTP_AUTHORIZATION=f'Bearer {token}').status_code, 401)


class SyncTests(ApiCase):
    def push(self, *items, **extra):
        response = self.post('sync/push/', {'transactions': list(items), **extra})
        self.assertEqual(response.status_code, 200, response.content)
        return response.json()

    def test_m1_every_transaction_has_a_client_id(self):
        self.upload('m.csv', 'Fecha;Concepto;Importe\n01/12/2026;A;-1\n01/12/2026;B;-2\n'.encode())
        ids = list(self.user.transactions.values_list('client_id', flat=True))
        self.assertEqual(len(set(ids)), 2)
        self.assertNotIn(None, ids)

    def test_m1_client_id_is_unique_per_user_only(self):
        item = {'local_id': 'tx_1', 'date': '2026-12-01', 'description': 'A', 'amount': -1}
        self.push(item)
        self.client.force_login(self.other)
        self.assertEqual(self.push(item)['created'][0]['status'], 'created')

    def test_confirming_on_mobile_clears_the_review_flag(self):
        tx = self.tx(-5, '2026-03-10', category=self.cat('Ocio'), is_pending=True)
        self.push({
            'client_id': tx.client_id, 'server_id': tx.id, 'date': '2026-03-10', 'description': tx.description,
            'amount': -5, 'type': 'expense', 'category_id': tx.category_id, 'base_updated_at': tx.updated_at.isoformat(),
        })
        tx.refresh_from_db()
        self.assertFalse(tx.is_pending)

    def test_m2_old_apps_cannot_move_the_date(self):
        tx = self.tx(-20.35, '2026-03-10', category=self.cat('Ropa'))
        result = self.push({
            'local_id': tx.client_id, 'server_id': tx.id, 'date': '2026-12-29', 'description': tx.description,
            'amount': -20.35, 'type': 'expense', 'category_id': self.cat('Ocio').id,
        })
        tx.refresh_from_db()
        self.assertEqual(result['created'][0]['status'], 'updated')
        self.assertEqual((tx.date, tx.category.name, tx.type), (date(2026, 3, 10), 'Ocio', 'expense'))

    def test_m4_identical_purchases_are_kept_and_retries_are_not_duplicated(self):
        coffees = [
            {'local_id': f'tx_{i}', 'date': '2026-12-29', 'description': 'Café', 'amount': -3} for i in range(2)
        ]
        self.push(*coffees)
        self.push(*coffees)
        self.assertEqual(self.user.transactions.count(), 2)

    def test_m5_conflict_is_reported_and_nothing_is_overwritten(self):
        tx = self.tx(-10, description='Original')
        base = tx.updated_at.isoformat()
        self.patch(f'transactions/{tx.id}/', {'description': 'Editado en web'})
        item = {
            'local_id': tx.client_id, 'server_id': tx.id, 'date': '2026-12-10', 'description': 'Editado en móvil',
            'amount': -10, 'type': 'expense', 'base_updated_at': base,
        }
        result = self.push(item)
        self.assertEqual(result['created'], [])
        server = result['conflicts'][0]['server']
        self.assertEqual(server['description'], 'Editado en web')
        # El usuario elige su versión: se reenvía sobre la versión actual del servidor.
        result = self.push({**item, 'base_updated_at': server['updated_at'], 'date': '2026-12-11'})
        tx.refresh_from_db()
        self.assertEqual(result['conflicts'], [])
        self.assertEqual((tx.description, tx.date), ('Editado en móvil', date(2026, 12, 11)))

    def test_m6_budgets_travel_both_ways_and_zero_removes_them(self):
        ocio = self.cat('Ocio')
        self.push(budgets=[{'category_id': str(ocio.id), 'amount': 80}])
        self.assertEqual(self.post('sync/pull/').json()['budgets'][0]['amount'], 80.0)
        self.push(budgets=[{'category_id': str(ocio.id), 'amount': 0}])
        self.assertEqual(self.post('sync/pull/').json()['budgets'], [])

    def test_m7_pagination_returns_everything_once(self):
        for i in range(7):
            self.tx(-1 - i)
        Transaction.objects.update(updated_at=datetime(2026, 12, 1, tzinfo=tz.utc))  # Mismo instante.
        with patch('api.sync_service.PAGE_SIZE', 3):
            seen, cursor = [], None
            while True:
                page = self.post('sync/pull/', {'paginate': True, 'cursor': cursor}).json()
                seen += [t['id'] for t in page['transactions']]
                cursor = page['next_cursor']
                if not page['has_more']:
                    break
        self.assertEqual(len(seen), 7)
        self.assertEqual(len(set(seen)), 7)

    def test_one_bad_item_does_not_block_the_rest(self):
        result = self.push(
            {'local_id': 'a', 'date': 'ayer', 'description': 'x', 'amount': -1},
            {'local_id': 'b', 'date': '2026-12-01', 'description': 'x', 'amount': 'NaN'},
            {'local_id': 'c', 'date': '2026-12-01', 'description': 'x', 'amount': -1},
        )
        self.assertEqual([e['local_id'] for e in result['errors']], ['a', 'b'])
        self.assertEqual([c['local_id'] for c in result['created']], ['c'])

    def test_deleted_on_the_server_is_not_revived(self):
        tx = self.tx(-5)
        self.client.delete(f'/api/transactions/{tx.id}/')
        result = self.push({'local_id': tx.client_id, 'date': '2026-12-10', 'description': 'z', 'amount': -5})
        self.assertEqual(result['created'][0]['status'], 'deleted')
        self.assertFalse(self.user.transactions.filter(is_deleted=False).exists())


class ParsingTests(SimpleTestCase):
    def test_w6_amounts(self):
        cases = {
            '-1.234,56': '-1234.56', '1.234,56 €': '1234.56', '1234,56': '1234.56', '1.234': '1234.00',
            '1.234.567': '1234567.00', '12.5': '12.50', '1,234.56': '1234.56', '-0,99': '-0.99', '(20,00)': '-20.00',
            '20,00-': '-20.00', '+15': '15.00', '\u22123,10': '-3.10',
        }
        for text, expected in cases.items():
            self.assertEqual(parse_amount(text), Decimal(expected), text)
        self.assertEqual(parse_amount(-54.32), Decimal('-54.32'))
        for empty in ('', None, 'abc', float('nan')):
            self.assertIsNone(parse_amount(empty))

    def test_w7_dates_day_first(self):
        for text in ('05-11-2026', '05/11/2026', '05.11.26', '2026-11-05', '2026-11-05 00:00:00'):
            self.assertEqual(parse_date(text), date(2026, 11, 5), text)
        self.assertIsNone(parse_date('Saldo'))

    def test_a5_whole_words_and_accents(self):
        self.assertFalse(contains_word('MEDIAMARKT', 'dia'))
        self.assertFalse(contains_word('BARBERIA', 'bar'))
        self.assertTrue(contains_word('Compra en DIA Valencia', 'dia'))
        self.assertTrue(contains_word('PANADERIA LOPEZ', 'panadería'))
        self.assertEqual(extract_keywords('COMPRA TARJETA Panadería López VALENCIA'), ['PANADERIA', 'LOPEZ'])

    def test_prompts_with_other_braces_do_not_fail(self):
        self.assertEqual(fill_prompt('{total:.2f} {otro} {"a"}', total=3), '3.00 {otro} {"a"}')


class ImportTests(ApiCase):
    def descriptions(self):
        return sorted(self.user.transactions.values_list('description', 'amount'))

    def test_w6_spanish_csv(self):
        for encoding in ('utf-8', 'cp1252'):
            Transaction.objects.all().delete()
            text = 'Extracto de cuenta;;\nFecha;Descripción;Importe\n01/12/2026;Panadería;-1.234,56\n'
            response = self.upload('m.csv', text.encode(encoding))
            self.assertEqual(response.status_code, 200, response.content)
            self.assertEqual(self.descriptions(), [('Panadería', Decimal('-1234.56'))])

    def test_w6_title_rows_and_debit_credit_columns(self):
        response = self.upload('m.xlsx', self.xlsx([
            ['CONSULTA DE MOVIMIENTOS', None, None, None],
            ['Fecha desde 01/12/2026 hasta 31/12/2026, importe en euros', None, None, None],
            ['F. Operativa', 'Concepto', 'Cargo', 'Abono'],
            ['07/12/2026', 'Luz', 40.5, None],
            ['08/12/2026', 'Nomina', None, 1800],
        ]))
        self.assertEqual(response.status_code, 200, response.content)
        self.assertEqual(self.descriptions(), [('Luz', Decimal('-40.50')), ('Nomina', Decimal('1800.00'))])

    def test_m4_repeated_rows_are_kept_and_reimport_adds_nothing(self):
        content = self.xlsx([
            ['Fecha', 'Concepto', 'Importe'],
            ['01/12/2026', 'Cafe Sol', -1.5], ['01/12/2026', 'Cafe Sol', -1.5], ['Total', '', ''],
        ])
        first, second = self.upload('m.xlsx', content).json(), self.upload('m.xlsx', content).json()
        self.assertEqual((first['transactions_created'], first['rows_unreadable']), (2, 1))
        self.assertEqual((second['transactions_created'], second['duplicates_skipped']), (0, 2))

    def test_unreadable_files_explain_the_problem(self):
        response = self.upload('m.csv', b'a;b;c\n1;2;3\n')
        self.assertEqual(response.status_code, 400)
        self.assertIn('Fecha', response.json()['error'])

    def test_recategorizing_corrects_the_rule(self):
        tx = self.tx(-10, description='COMPRA TARJETA ZARA')
        self.patch(f'transactions/{tx.id}/', {'category': self.cat('Ocio').id})
        self.patch(f'transactions/{tx.id}/', {'category': self.cat('Ropa').id})
        rule = ClassificationRule.objects.get()
        self.assertEqual((rule.keyword, rule.category.name), ('ZARA', 'Ropa'))
        self.assertEqual(find_category_by_learning(self.user, 'ZARA MADRID', [rule]).name, 'Ropa')


    def test_new_users_get_known_merchants_categorized(self):
        self.upload('m.csv', (
            'Fecha;Concepto;Importe\n01/12/2026;MERCADONA VALENCIA;-20\n02/12/2026;NÓMINA ACME;1500\n'
            '03/12/2026;DEVOLUCION MERCADONA;5\n04/12/2026;MEDIAMARKT;-60\n'
        ).encode())
        found = {t.description: t.category and t.category.name for t in self.user.transactions.select_related('category')}
        self.assertEqual(found, {
            'MERCADONA VALENCIA': 'Alimentación', 'NÓMINA ACME': 'Nómina', 'DEVOLUCION MERCADONA': None, 'MEDIAMARKT': None,
        })

    def test_deleting_a_transaction_releases_its_invoice(self):
        for delete in (
            lambda tx: self.client.delete(f'/api/transactions/{tx.id}/'),
            lambda tx: self.post('sync/push/', {'deleted_ids': [tx.id]}),
        ):
            tx = self.tx(-5)
            self.client.post('/api/documents/upload/', {
                'file': SimpleUploadedFile('f.pdf', PDF), 'transaction_id': tx.id,
            })
            delete(tx)
            document = Document.objects.get()
            self.assertEqual((document.transaction, document.status), (None, 'unmatched'))
            document.delete()


class WebFeatureTests(ApiCase):
    def test_w2_presets_are_never_duplicated(self):
        ensure_system_presets(self.user)
        ensure_system_presets(self.user)
        self.assertEqual(TaxFilterPreset.objects.filter(user=self.user).count(), 7)
        self.assertEqual(self.client.get('/api/tax/summary/?year=2026').status_code, 200)

    def test_w3_tax_exports(self):
        self.tx(-1234.5, category=self.cat('Hogar'), description='Donación')
        csv = self.client.get('/api/tax/export/?year=2026&file_format=csv')
        self.assertEqual(csv['Content-Type'], 'text/csv; charset=utf-8')
        self.assertIn('Donación;-1234,50', csv.content.decode('utf-8-sig'))
        xlsx = self.client.get('/api/tax/export/?year=2026&file_format=xlsx')
        self.assertEqual(xlsx.content[:2], b'PK')

    def test_w4_quick_expense_uses_the_users_own_account(self):
        response = self.post('transactions/', {
            'description': 'Café', 'amount': 2.5, 'date': '2026-12-29', 'type': 'expense',
        })
        self.assertEqual(response.status_code, 201, response.content)
        tx = Transaction.objects.get()
        self.assertEqual((tx.account.user, tx.amount), (self.user, Decimal('-2.50')))

    def test_editing_keeps_sign_and_type_consistent(self):
        tx = self.tx(-10)
        self.patch(f'transactions/{tx.id}/', {'amount': 25})
        tx.refresh_from_db()
        self.assertEqual(tx.amount, Decimal('-25.00'))
        self.patch(f'transactions/{tx.id}/', {'type': 'income'})
        tx.refresh_from_db()
        self.assertEqual(tx.amount, Decimal('25.00'))

    def test_w5_ai_works_without_and_with_a_model(self):
        UserConsent.objects.create(user=self.user, consent_type='ai_processing', granted=True)
        self.tx(-10, day=date.today(), category=self.cat('Ocio'))
        with patch('api.insights.get_llm_client', return_value=(None, 'Heurístico')):
            self.assertEqual(self.post('alerts/generate_insights/').status_code, 200)
            self.assertEqual(self.post('budgets/get_advice/', {'month': '2026-12-01'}).status_code, 200)
        client = LLMClient('http://llm.test/v1', 'k', 'm')
        with patch('api.insights.get_llm_client', return_value=(client, 'LM Studio (local)')), \
                patch('api.insights.requests.post') as request:
            request.return_value.json.return_value = {'choices': [{'message': {'content': '<think>x</think>Bien'}}]}
            self.post('alerts/generate_insights/')
        self.assertIn('Ocio: 10.00€', request.call_args.kwargs['json']['messages'][1]['content'])
        self.assertTrue(self.user.alerts.filter(message__endswith='Bien').exists())

    def test_external_ai_needs_its_own_consent(self):
        UserConsent.objects.create(user=self.user, consent_type='ai_processing', granted=True)
        with patch('api.insights.get_llm_client', return_value=(LLMClient('http://x', 'k', 'm'), 'OpenAI')), \
                patch('api.insights.requests.post') as request:
            self.post('alerts/generate_insights/')
            self.post('budgets/get_advice/', {'month': '2026-12-01'})
        request.assert_not_called()

    def test_w9_zero_removes_a_budget(self):
        ocio = self.cat('Ocio').id
        for amount in (50, 0):
            self.post('budgets/bulk_save/', {
                'month': '2026-12-01', 'budgets': [{'category_id': ocio, 'amount': amount}],
            })
        self.assertFalse(Budget.objects.exists())

    def test_w10_demo_bank_is_labelled_and_removable(self):
        self.assertTrue(self.client.get('/api/banking/institutions/').json()[0]['is_demo'])
        created = self.post('banking/connections/', {'institution_id': 'sabadell'}).json()
        self.client.get(f"/api/banking/callback/?state={created['provider_connection_id']}")
        self.assertTrue(self.user.transactions.filter(is_deleted=False).exists())
        self.client.delete(f"/api/banking/connections/{created['connection_id']}/")
        self.assertFalse(self.user.transactions.filter(is_deleted=False).exists())

    @override_settings(BANKING_DEMO_ENABLED=False)
    def test_w10_no_fake_banks_in_production(self):
        self.assertEqual(self.client.get('/api/banking/institutions/').json(), [])
        self.assertEqual(self.post('banking/connections/', {'institution_id': 'sabadell'}).status_code, 503)
        self.assertFalse(BankConnection.objects.exists())

    def test_invalid_dates_are_a_400(self):
        for path in ('budgets/comparison/?month=x', 'budgets/?month=x', 'transactions/?date_after=x'):
            self.assertEqual(self.client.get(f'/api/{path}').status_code, 400, path)

    def test_listing_does_not_query_once_per_transaction(self):
        for i in range(5):
            self.tx(-1 - i, category=self.cat('Ocio'))
        with self.assertNumQueries(6):  # sesión, usuario, movimientos, documentos y auditoría (2)
            self.client.get('/api/transactions/')


class NumbersTests(ApiCase):
    def test_n1_total_spent_has_a_single_definition(self):
        self.tx(-100, category=self.cat('Hogar'))
        self.tx(-30)
        self.tx(-500, kind='transfer')
        data = self.client.get('/api/budgets/comparison/?month=2026-12-01').json()
        self.assertEqual((data['total_spent'], data['uncategorized_spent']), (130.0, 30.0))
        metrics = self.client.get('/api/tax/summary/?year=2026').json()['metrics']
        self.assertEqual(metrics['total_expense'], 130.0)

    def test_n3_newest_first(self):
        for day in ('2026-01-05', '2026-12-05', '2026-06-05'):
            self.tx(-1, day)
        days = [t['date'] for t in self.client.get('/api/transactions/').json()]
        self.assertEqual(days, ['2026-12-05', '2026-06-05', '2026-01-05'])

    def test_n4_biggest_expense_is_the_biggest(self):
        self.tx(-800, date.today(), category=self.cat('Hogar'))
        self.tx(-10, date.today(), category=self.cat('Ocio'))
        self.assertIn('Hogar', generate_insights_heuristic(self.user)[0]['message'])

    def test_n5_interest_and_own_transfers_are_not_salary(self):
        created = self.post('banking/connections/', {'institution_id': 'sabadell'}).json()
        self.client.get(f"/api/banking/callback/?state={created['provider_connection_id']}")
        interest = self.user.transactions.filter(description__contains='intereses')
        self.assertEqual({t.category.name for t in interest}, {'Otros ingresos'})
        self.assertEqual({t.type for t in self.user.transactions.filter(description__contains='Traspaso')}, {'transfer'})
