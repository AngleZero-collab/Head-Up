"""Create a new local Compose settings file without printing or replacing secrets."""
from getpass import getpass
import os
import re
import secrets

def read(label, hidden=False):
    value = (getpass if hidden else input)(label + ' > ')
    if not value or any(c in value for c in ("'", "\\", "\r", "\n")):
        raise SystemExit("A value is required. Avoid quotes, backslashes and newlines.")
    return value

def main():
    path = '.env.cloud'
    if os.path.exists(path):
        raise SystemExit("Existing .env.cloud preserved. Edit that file in place.")
    domain = read('Public hostname without scheme')
    if not re.fullmatch(r'[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+', domain):
        raise SystemExit('Use a DNS hostname only')
    recipient = read('Public age recipient')
    if not re.fullmatch(r'age1[0-9a-z]{58}', recipient):
        raise SystemExit('Use an age public recipient, never the secret key')
    port = read('SMTP port (587 STARTTLS or 465 TLS)')
    if port not in ('587', '465'):
        raise SystemExit('Unsupported SMTP port')
    settings = dict(HEADUP_DOMAIN=domain, BACKUP_RECIPIENT=recipient,
                    POSTGRES_PASSWORD=secrets.token_hex(32), SECRET_KEY=secrets.token_hex(48),
                    BACKUP_ENCRYPTION_KEY=secrets.token_hex(32),
                    SMTP_PORT=port, SMTP_SSL=str(port == '465').lower(),
                    SMTP_HOST=read('SMTP hostname'), SMTP_USERNAME=read('SMTP username'),
                    SMTP_PASSWORD=read('SMTP password', True), SMTP_FROM=read('Sender email'),
                    ADMIN_EMAIL=read('First admin email'), ADMIN_PASSWORD=read('Admin password', True))
    if not 12 <= len(settings['ADMIN_PASSWORD']) <= 128:
        raise SystemExit('Choose a 12-128 character admin password')
    with os.fdopen(os.open(path, os.O_CREAT | os.O_WRONLY | os.O_EXCL, 0o600), 'w', encoding='utf8') as f:
        for key, value in settings.items():
            f.write(f"{key}='{value}'\n")
    print('Created .env.cloud. Keep it private and save an encrypted copy offline.')

if __name__ == '__main__':
    main()
