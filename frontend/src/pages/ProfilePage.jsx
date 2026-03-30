import { useEffect, useState } from 'react';
import Input from '../components/common/Input';
import Button from '../components/common/Button';
import Alert from '../components/feedback/Alert';
import useAuth from '../hooks/useAuth';
import { updateUser } from '../services/userService';

function ProfilePage() {
  const { user, role, hydrateFromStorage } = useAuth();
  const [form, setForm] = useState({ firstName: '', lastName: '' });
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState('');

  useEffect(() => {
    if (user) {
      setForm({ firstName: user.firstName || '', lastName: user.lastName || '' });
    }
  }, [user]);

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const handleSubmit = async (event) => {
    event.preventDefault();
    setError('');
    setSuccess('');

    if (!form.firstName.trim() || !form.lastName.trim()) {
      setError('First name and last name are required.');
      return;
    }

    setSaving(true);
    try {
      await updateUser(user.id, { firstName: form.firstName.trim(), lastName: form.lastName.trim() }, role);
      setSuccess('Profile updated successfully.');
      hydrateFromStorage();
    } catch (err) {
      setError(err?.message || 'Failed to update profile.');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-4 p-4">
      <section className="min-h-[calc(100vh-112px)] overflow-hidden">
        <header className="border-b border-crm-border px-4 py-4 sm:px-5">
          <h1 className="text-3xl font-semibold text-crm-text">My Profile</h1>
        </header>

        <div className="p-4 sm:p-5">
          <form className="max-w-md space-y-4" onSubmit={handleSubmit} noValidate>
            <Alert tone="danger" message={error} />
            <Alert tone="success" message={success} />

            <div className="space-y-1">
              <p className="text-sm text-crm-textMuted">Email</p>
              <p className="text-sm text-crm-text">{user?.email}</p>
            </div>

            <div className="space-y-1">
              <p className="text-sm text-crm-textMuted">Role</p>
              <p className="text-sm text-crm-text uppercase">{role}</p>
            </div>

            <Input
              id="profile-first-name"
              label="First Name"
              name="firstName"
              value={form.firstName}
              onChange={handleChange}
            />
            <Input
              id="profile-last-name"
              label="Last Name"
              name="lastName"
              value={form.lastName}
              onChange={handleChange}
            />

            <Button type="submit" loading={saving}>
              Save Changes
            </Button>
          </form>
        </div>
      </section>
    </div>
  );
}

export default ProfilePage;
