#!/bin/bash
set -e

echo "=== FinancIAs — Starting up ==="

# Create logs directory
mkdir -p /app/backend/logs

# Wait for PostgreSQL to be ready
if [ "$DB_ENGINE" != "sqlite3" ]; then
    echo ">>> Waiting for PostgreSQL at ${DB_HOST:-localhost}:${DB_PORT:-5432}..."
    ready=false
    for i in $(seq 1 30); do
        if python -c "
import os, socket
socket.create_connection((os.environ.get('DB_HOST', 'localhost'), int(os.environ.get('DB_PORT', '5432'))), 2).close()
" 2>/dev/null; then
            echo "  PostgreSQL is ready!"
            ready=true
            break
        fi
        echo "  Attempt $i/30 — waiting..."
        sleep 2
    done
    if [ "$ready" != true ]; then
        echo "  ERROR: PostgreSQL is not reachable" >&2
        exit 1
    fi
fi

# Run migrations
echo ">>> Running migrations..."
python manage.py migrate --noinput

# Collect static files (frontend dist + Django admin)
echo ">>> Collecting static files..."
python manage.py collectstatic --noinput

# Rate limits are shared between workers through the database cache
python manage.py createcachetable

# Create the admin user only when a password is provided. Never use a default one.
if [ -n "$ADMIN_PASSWORD" ]; then
    echo ">>> Ensuring admin user exists..."
    python manage.py shell -c "
import os
from django.contrib.auth import get_user_model
from django.contrib.auth.password_validation import validate_password
User = get_user_model()
name = os.environ.get('ADMIN_USERNAME', 'admin')
if not User.objects.filter(username=name).exists():
    validate_password(os.environ['ADMIN_PASSWORD'])
    User.objects.create_superuser(name, os.environ.get('ADMIN_EMAIL', ''), os.environ['ADMIN_PASSWORD'])
    print('  Admin user created')
"
fi

# Older versions created admin/admin on every deployment: disable that password.
python manage.py shell -c "
import os
from django.contrib.auth import get_user_model
for user in get_user_model().objects.filter(is_superuser=True, username='admin'):
    if user.check_password('admin'):
        user.set_password(os.environ.get('ADMIN_PASSWORD') or None)  # None = unusable password
        user.save()
        print('  WARNING: insecure admin/admin password replaced. Without ADMIN_PASSWORD, run: python manage.py changepassword admin')
"

echo ">>> Starting Gunicorn on port ${PORT:-8000}..."
exec gunicorn backend.wsgi:application \
    --bind 0.0.0.0:${PORT:-8000} \
    --workers ${GUNICORN_WORKERS:-2} \
    --timeout 120 \
    --access-logfile - \
    --error-logfile -
