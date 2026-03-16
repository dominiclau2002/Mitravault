import { useEffect, useMemo, useState } from 'react';
import Card from '../../components/common/Card';
import Button from '../../components/common/Button';
import Input from '../../components/common/Input';
import TextArea from '../../components/common/TextArea';
import Select from '../../components/common/Select';
import { formatDate } from '../../utils/formatters';
import { hasErrors, isRequired, isValidEmail, isValidPhone } from '../../utils/validators';

const genderOptions = [
  { label: 'Prefer Not To Say', value: 'prefer not to say' },
  { label: 'Female', value: 'Female' },
  { label: 'Male', value: 'Male' },
  { label: 'Non-binary', value: 'Non-binary' },
];

const splitName = (fullName = '') => {
  const parts = String(fullName).trim().split(/\s+/).filter(Boolean);
  return {
    firstName: parts[0] || '',
    lastName: parts.length > 1 ? parts.slice(1).join(' ') : '',
  };
};

const buildFormState = (client) => {
  const fallbackNames = splitName(client?.fullName || '');

  return {
    firstName: client?.firstName || fallbackNames.firstName,
    lastName: client?.lastName || fallbackNames.lastName,
    dateOfBirth: client?.dateOfBirth || client?.dob || '',
    gender: client?.gender || 'prefer not to say',
    email: client?.email || '',
    phone: client?.phone || '',
    address: client?.address || '',
    city: client?.city || '',
    state: client?.state || '',
    country: client?.country || '',
    postalCode: client?.postalCode || '',
  };
};

const validateProfileForm = (form) => {
  const errors = {};

  if (!isRequired(form.firstName)) {
    errors.firstName = 'First name is required.';
  }

  if (!isRequired(form.lastName)) {
    errors.lastName = 'Last name is required.';
  }

  if (!isRequired(form.dateOfBirth)) {
    errors.dateOfBirth = 'Date of birth is required.';
  }

  if (!isRequired(form.gender)) {
    errors.gender = 'Gender is required.';
  }

  if (!isValidEmail(form.email)) {
    errors.email = 'Enter a valid email address.';
  }

  if (!isValidPhone(form.phone)) {
    errors.phone = 'Enter a valid phone number.';
  }

  if (!isRequired(form.address)) {
    errors.address = 'Address is required.';
  }

  if (!isRequired(form.city)) {
    errors.city = 'City is required.';
  }

  if (!isRequired(form.state)) {
    errors.state = 'State is required.';
  }

  if (!isRequired(form.country)) {
    errors.country = 'Country is required.';
  }

  if (!isRequired(form.postalCode)) {
    errors.postalCode = 'Postal code is required.';
  }

  return errors;
};

function ClientProfileView({ client, onSave, loading }) {
  const [isEditMode, setEditMode] = useState(false);
  const [form, setForm] = useState(buildFormState(client));
  const [errors, setErrors] = useState({});

  useEffect(() => {
    setForm(buildFormState(client));
  }, [client]);

  const isValid = useMemo(() => !hasErrors(validateProfileForm(form || {})), [form]);

  if (!client) {
    return null;
  }

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const handleSave = async () => {
    const nextErrors = validateProfileForm(form);
    setErrors(nextErrors);

    if (hasErrors(nextErrors)) {
      return;
    }

    const saved = await onSave(form);
    setForm(buildFormState(saved));
    setEditMode(false);
  };

  const cancelEdit = () => {
    setForm(buildFormState(client));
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
            id="profile-first-name"
            name="firstName"
            label="First Name"
            value={form.firstName}
            onChange={handleChange}
            error={errors.firstName}
          />
          <Input
            id="profile-last-name"
            name="lastName"
            label="Last Name"
            value={form.lastName}
            onChange={handleChange}
            error={errors.lastName}
          />
          <Input
            id="profile-date-of-birth"
            name="dateOfBirth"
            label="Date of Birth"
            type="date"
            value={form.dateOfBirth}
            onChange={handleChange}
            error={errors.dateOfBirth}
          />
          <Select
            id="profile-gender"
            name="gender"
            label="Gender"
            value={form.gender}
            onChange={handleChange}
            options={genderOptions}
            error={errors.gender}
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
          <TextArea
            id="profile-address"
            name="address"
            label="Address"
            value={form.address}
            onChange={handleChange}
            error={errors.address}
            containerClassName="md:col-span-2"
          />
          <Input
            id="profile-city"
            name="city"
            label="City"
            value={form.city}
            onChange={handleChange}
            error={errors.city}
          />
          <Input
            id="profile-state"
            name="state"
            label="State"
            value={form.state}
            onChange={handleChange}
            error={errors.state}
          />
          <Input
            id="profile-country"
            name="country"
            label="Country"
            value={form.country}
            onChange={handleChange}
            error={errors.country}
          />
          <Input
            id="profile-postal-code"
            name="postalCode"
            label="Postal Code"
            value={form.postalCode}
            onChange={handleChange}
            error={errors.postalCode}
          />
        </div>
      ) : (
        <dl className="grid gap-4 md:grid-cols-2">
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Full Name</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.fullName || '-'}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Gender</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.gender || '-'}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Email</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.email || '-'}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Phone</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.phone || '-'}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Date of Birth</dt>
            <dd className="mt-1 text-sm text-crm-text">{formatDate(client.dateOfBirth || client.dob)}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Last Updated</dt>
            <dd className="mt-1 text-sm text-crm-text">{formatDate(client.updatedAt)}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">City</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.city || '-'}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">State</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.state || '-'}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Country</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.country || '-'}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Postal Code</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.postalCode || '-'}</dd>
          </div>
          <div className="md:col-span-2">
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Address</dt>
            <dd className="mt-1 text-sm text-crm-text">{client.address || '-'}</dd>
          </div>
        </dl>
      )}
    </Card>
  );
}

export default ClientProfileView;
