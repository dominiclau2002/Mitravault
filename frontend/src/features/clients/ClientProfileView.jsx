import { useEffect, useMemo, useState } from 'react';
import Card from '../../components/common/Card';
import Button from '../../components/common/Button';
import Input from '../../components/common/Input';
import TextArea from '../../components/common/TextArea';
import { maskNric, formatDate } from '../../utils/formatters';
import { validateClientPayload, hasErrors } from '../../utils/validators';

function ClientProfileView({ client, onSave, loading }) {
  const [isEditMode, setEditMode] = useState(false);
  const [form, setForm] = useState(client || {});
  const [errors, setErrors] = useState({});

  useEffect(() => {
    setForm(client || {});
  }, [client]);

  const isValid = useMemo(() => !hasErrors(validateClientPayload(form || {})), [form]);

  if (!client) {
    return null;
  }

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const handleSave = async () => {
    const nextErrors = validateClientPayload(form);
    setErrors(nextErrors);

    if (hasErrors(nextErrors)) {
      return;
    }

    const saved = await onSave(form);
    setForm(saved);
    setEditMode(false);
  };

  const cancelEdit = () => {
    setForm(client);
    setErrors({});
    setEditMode(false);
  };

  return (
    <Card
      title="Client Profile"
      subtitle="Review and maintain client KYC details."
      actions={
        isEditMode ? (
          <div className="flex gap-2">
            <Button variant="ghost" onClick={cancelEdit}>
              Cancel
            </Button>
            <Button loading={loading} onClick={handleSave} disabled={!isValid}>
              Save
            </Button>
          </div>
        ) : (
          <Button onClick={() => setEditMode(true)}>Edit</Button>
        )
      }
    >
      {isEditMode ? (
        <div className="grid gap-3 md:grid-cols-2">
          <Input
            id="profile-name"
            name="fullName"
            label="Full Name"
            value={form.fullName}
            onChange={handleChange}
            error={errors.fullName}
          />
          <Input
            id="profile-nric"
            name="nric"
            label="NRIC"
            value={form.nric}
            onChange={handleChange}
            error={errors.nric}
          />
          <Input
            id="profile-email"
            name="email"
            label="Email"
            type="email"
            value={form.email}
            onChange={handleChange}
            error={errors.email}
          />
          <Input
            id="profile-phone"
            name="phone"
            label="Phone"
            value={form.phone}
            onChange={handleChange}
            error={errors.phone}
          />
          <Input
            id="profile-dob"
            name="dob"
            label="Date of Birth"
            type="date"
            value={form.dob}
            onChange={handleChange}
            error={errors.dob}
          />
          <TextArea
            id="profile-address"
            name="address"
            label="Address"
            value={form.address}
            onChange={handleChange}
            error={errors.address}
            containerClassName="md:col-span-2"
          />
        </div>
      ) : (
        <dl className="grid gap-4 md:grid-cols-2">
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Full Name</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.fullName}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">NRIC</dt>
            <dd className="mt-1 text-sm text-crm-text">{maskNric(client.nric)}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Email</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.email}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Phone</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.phone}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Date of Birth</dt>
            <dd className="mt-1 text-sm text-crm-text">{formatDate(client.dob)}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Last Updated</dt>
            <dd className="mt-1 text-sm text-crm-text">{formatDate(client.updatedAt)}</dd>
          </div>
          <div className="md:col-span-2">
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Address</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.address}</dd>
          </div>
        </dl>
      )}
    </Card>
  );
}

export default ClientProfileView;
