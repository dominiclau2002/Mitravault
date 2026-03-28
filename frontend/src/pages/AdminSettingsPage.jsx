import { useEffect, useState } from 'react';
import Button from '../components/common/Button';
import Card from '../components/common/Card';
import Input from '../components/common/Input';
import Alert from '../components/feedback/Alert';
import PageShell from '../components/layout/PageShell';
import useToast from '../hooks/useToast';
import { apiRequest } from '../services/apiClient';
import { isValidEmail } from '../utils/validators';

const ADMIN_SETTINGS_STORAGE_KEY = 'crm_admin_settings_v1';

const DEFAULT_SETTINGS = {
  requireMfaForAdmins: true,
  notifyOnNewUser: true,
  notificationEmail: '',
};

const readStoredSettings = () => {
  if (typeof window === 'undefined') {
    return { ...DEFAULT_SETTINGS };
  }

  try {
    const raw = localStorage.getItem(ADMIN_SETTINGS_STORAGE_KEY);
    if (!raw) {
      return { ...DEFAULT_SETTINGS };
    }

    const parsed = JSON.parse(raw);
    return {
      requireMfaForAdmins: Boolean(parsed.requireMfaForAdmins ?? DEFAULT_SETTINGS.requireMfaForAdmins),
      notifyOnNewUser: Boolean(parsed.notifyOnNewUser ?? DEFAULT_SETTINGS.notifyOnNewUser),
      notificationEmail: String(parsed.notificationEmail ?? DEFAULT_SETTINGS.notificationEmail),
    };
  } catch {
    return { ...DEFAULT_SETTINGS };
  }
};

function AdminSettingsPage() {
  const { showSuccess } = useToast();
  const [settings, setSettings] = useState({ ...DEFAULT_SETTINGS });
  const [savedSettings, setSavedSettings] = useState({ ...DEFAULT_SETTINGS });
  const [submitError, setSubmitError] = useState('');
  const [saving, setSaving] = useState(false);
  const [testEmailSending, setTestEmailSending] = useState(false);
  const [testEmailError, setTestEmailError] = useState('');
  const [testEmailSent, setTestEmailSent] = useState(false);

  useEffect(() => {
    const stored = readStoredSettings();
    setSettings(stored);
    setSavedSettings(stored);
  }, []);

  const hasUnsavedChanges = JSON.stringify(settings) !== JSON.stringify(savedSettings);

  const handleSendTestEmail = async () => {
    setTestEmailError('');
    setTestEmailSent(false);
    setTestEmailSending(true);
    try {
      await apiRequest('/api/v1/monitoring/test-email', { method: 'POST' });
      setTestEmailSent(true);
      showSuccess('Test email queued — check lauweibin77@gmail.com.');
    } catch (error) {
      setTestEmailError(error?.message || 'Failed to send test email.');
    } finally {
      setTestEmailSending(false);
    }
  };

  const handleFieldChange = (event) => {
    const { name, value, type, checked } = event.target;
    setSettings((previous) => ({
      ...previous,
      [name]: type === 'checkbox' ? checked : value,
    }));
  };

  const handleResetDefaults = () => {
    setSettings({ ...DEFAULT_SETTINGS });
    setSubmitError('');
  };

  const handleSubmit = async (event) => {
    event.preventDefault();
    setSubmitError('');

    if (settings.notificationEmail && !isValidEmail(settings.notificationEmail)) {
      setSubmitError('Enter a valid notification email.');
      return;
    }

    setSaving(true);

    try {
      // TODO(admin-settings-api): Replace localStorage persistence with an admin settings endpoint.
      const payload = {
        ...settings,
        notificationEmail: settings.notificationEmail.trim().toLowerCase(),
      };
      localStorage.setItem(ADMIN_SETTINGS_STORAGE_KEY, JSON.stringify(payload));
      setSettings(payload);
      setSavedSettings(payload);
      showSuccess('Settings saved.');
    } catch (error) {
      setSubmitError(error?.message || 'Failed to save settings.');
    } finally {
      setSaving(false);
    }
  };

  return (
    <PageShell title="Settings" subtitle="Configure admin-level platform behavior.">
      <form className="space-y-4" onSubmit={handleSubmit} noValidate>
        <Alert tone="danger" title="Unable to save settings" message={submitError} />

        <Card title="Admin Settings" subtitle="Basic platform settings.">
          <div className="space-y-3">
            <label className="flex items-center gap-2 text-sm text-crm-text">
              <input
                id="settings-require-mfa"
                name="requireMfaForAdmins"
                type="checkbox"
                checked={settings.requireMfaForAdmins}
                onChange={handleFieldChange}
                className="h-4 w-4 rounded border-crm-border bg-crm-surface text-crm-primary focus:ring-2 focus:ring-crm-primary/50"
              />
              Require MFA for admin logins
            </label>

            <label className="flex items-center gap-2 text-sm text-crm-text">
              <input
                id="settings-notify-new-user"
                name="notifyOnNewUser"
                type="checkbox"
                checked={settings.notifyOnNewUser}
                onChange={handleFieldChange}
                className="h-4 w-4 rounded border-crm-border bg-crm-surface text-crm-primary focus:ring-2 focus:ring-crm-primary/50"
              />
              Send notification when a new user is created
            </label>

            <Input
              id="settings-notification-email"
              name="notificationEmail"
              type="email"
              label="Notification Email"
              placeholder="e.g., admin-alerts@company.com"
              value={settings.notificationEmail}
              onChange={handleFieldChange}
              helperText="Optional."
            />
          </div>
        </Card>

        <Card title="Email Integration Test" subtitle="Send a test email to verify the SES pipeline is working end-to-end.">
          <div className="space-y-3">
            <p className="text-sm text-crm-textMuted">
              Sends a test email through the full pipeline (outbox → SQS → email-worker → SES) to{' '}
              <span className="font-mono text-crm-text">lauweibin77@gmail.com</span>.
            </p>
            <Alert tone="danger" title="Test email failed" message={testEmailError} />
            <Alert tone="success" title="Test email queued" message={testEmailSent ? 'Check your inbox at lauweibin77@gmail.com.' : ''} />
            <Button
              type="button"
              variant="secondary"
              loading={testEmailSending}
              onClick={handleSendTestEmail}
            >
              Send Test Email
            </Button>
          </div>
        </Card>

        <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
          <p className="text-xs text-crm-textMuted">
            {hasUnsavedChanges ? 'You have unsaved changes.' : 'All changes saved.'}
          </p>
          <div className="flex flex-wrap items-center gap-2">
            <Button type="button" variant="secondary" onClick={handleResetDefaults} disabled={saving}>
              Reset Defaults
            </Button>
            <Button type="submit" loading={saving} disabled={!hasUnsavedChanges}>
              Save Settings
            </Button>
          </div>
        </div>
      </form>
    </PageShell>
  );
}

export default AdminSettingsPage;
