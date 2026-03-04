import { useEffect, useMemo, useState } from 'react';
import Button from '../../components/common/Button';
import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import { hasErrors, isRequired, isValidEmail, isValidPhone } from '../../utils/validators';

const defaultForm = {
  firstName: '',
  lastName: '',
  dob: '',
  gender: 'prefer_not_to_say',
  email: '',
  phone: '',
  address: '',
  city: '',
  state: '',
  country: '',
  postalCode: '',
};

const genderOptions = [
  { label: 'Prefer Not To Say', value: 'prefer_not_to_say' },
  { label: 'Female', value: 'female' },
  { label: 'Male', value: 'male' },
  { label: 'Other', value: 'other' },
];

const validateForm = (form) => {
  const errors = {};

  if (!isRequired(form.firstName)) {
    errors.firstName = 'First name is required.';
  }

  if (!isRequired(form.lastName)) {
    errors.lastName = 'Last name is required.';
  }

  if (!isRequired(form.dob)) {
    errors.dob = 'Date of birth is required.';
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

const generateSyntheticNric = () => {
  const digits = String(Math.floor(1000000 + Math.random() * 9000000));
  const suffix = String.fromCharCode(65 + Math.floor(Math.random() * 26));
  return `S${digits}${suffix}`;
};

const mapFormToPayload = (form) => ({
  fullName: `${form.firstName.trim()} ${form.lastName.trim()}`.trim(),
  nric: generateSyntheticNric(),
  email: form.email.trim().toLowerCase(),
  phone: form.phone.trim(),
  address: `${form.address.trim()}, ${form.city.trim()}, ${form.state.trim()}, ${form.country.trim()} ${form.postalCode.trim()}`,
  dob: form.dob,
  gender: form.gender,
});

function CreateClientModal({ isOpen, onClose, onSubmit, loading }) {
  const [form, setForm] = useState(defaultForm);
  const [errors, setErrors] = useState({});

  useEffect(() => {
    if (!isOpen) {
      return undefined;
    }

    const onKeyDown = (event) => {
      if (event.key === 'Escape') {
        onClose?.();
      }
    };

    document.addEventListener('keydown', onKeyDown);
    return () => document.removeEventListener('keydown', onKeyDown);
  }, [isOpen, onClose]);

  const isFormValid = useMemo(() => !hasErrors(validateForm(form)), [form]);

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((previous) => ({ ...previous, [name]: value }));
  };

  const handleClose = () => {
    if (loading) {
      return;
    }

    setForm(defaultForm);
    setErrors({});
    onClose?.();
  };

  const handleSubmit = async (event) => {
    event.preventDefault();

    const nextErrors = validateForm(form);
    setErrors(nextErrors);
    if (hasErrors(nextErrors)) {
      return;
    }

    await onSubmit(mapFormToPayload(form));
    setForm(defaultForm);
    setErrors({});
  };

  if (!isOpen) {
    return null;
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto bg-black/70 p-4 sm:p-8"
      role="dialog"
      aria-modal="true"
      aria-label="Create New Client"
      onMouseDown={handleClose}
    >
      <div
        className="w-full max-w-2xl rounded-panel border border-crm-border bg-crm-surface p-5 shadow-panel sm:p-6"
        onMouseDown={(event) => event.stopPropagation()}
      >
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 className="text-3xl font-semibold text-crm-text">Create New Client</h2>
            <p className="mt-2 max-w-2xl text-sm text-crm-textMuted">
              Fill in the client&apos;s details to create a new profile. The client will be automatically assigned to
              you.
            </p>
          </div>
          <button
            type="button"
            className="inline-flex h-8 w-8 items-center justify-center rounded-md border border-crm-border bg-transparent text-xl leading-none text-crm-textMuted transition-colors hover:bg-crm-surfaceAlt hover:text-crm-text"
            onClick={handleClose}
            aria-label="Close create client modal"
          >
            x
          </button>
        </div>

        <form className="mt-6 space-y-4" onSubmit={handleSubmit} noValidate>
          <div className="grid gap-3 sm:grid-cols-2">
            <Input
              id="create-client-first-name"
              name="firstName"
              label="First Name *"
              placeholder="e.g., Aisha"
              value={form.firstName}
              onChange={handleChange}
              error={errors.firstName}
              aria-label="Client first name"
            />
            <Input
              id="create-client-last-name"
              name="lastName"
              label="Last Name *"
              placeholder="e.g., Tan"
              value={form.lastName}
              onChange={handleChange}
              error={errors.lastName}
              aria-label="Client last name"
            />
            <Input
              id="create-client-dob"
              name="dob"
              type="date"
              label="Date of Birth *"
              placeholder="dd/mm/yyyy"
              value={form.dob}
              onChange={handleChange}
              error={errors.dob}
              aria-label="Client date of birth"
            />
            <Select
              id="create-client-gender"
              name="gender"
              label="Gender *"
              value={form.gender}
              onChange={handleChange}
              options={genderOptions}
              error={errors.gender}
              aria-label="Client gender"
            />
          </div>

          <Input
            id="create-client-email"
            name="email"
            type="email"
            label="Email *"
            placeholder="e.g., aisha.tan@example.com"
            value={form.email}
            onChange={handleChange}
            error={errors.email}
            aria-label="Client email"
          />

          <Input
            id="create-client-phone"
            name="phone"
            label="Phone *"
            placeholder="e.g., +6591234567"
            value={form.phone}
            onChange={handleChange}
            error={errors.phone}
            aria-label="Client phone"
          />

          <Input
            id="create-client-address"
            name="address"
            label="Address *"
            placeholder="e.g., 123 River Valley Rd"
            value={form.address}
            onChange={handleChange}
            error={errors.address}
            aria-label="Client address line"
          />

          <div className="grid gap-3 sm:grid-cols-2">
            <Input
              id="create-client-city"
              name="city"
              label="City *"
              placeholder="e.g., Singapore"
              value={form.city}
              onChange={handleChange}
              error={errors.city}
              aria-label="Client city"
            />
            <Input
              id="create-client-state"
              name="state"
              label="State *"
              placeholder="e.g., SG"
              value={form.state}
              onChange={handleChange}
              error={errors.state}
              aria-label="Client state"
            />
            <Input
              id="create-client-country"
              name="country"
              label="Country *"
              placeholder="e.g., SG"
              value={form.country}
              onChange={handleChange}
              error={errors.country}
              aria-label="Client country"
            />
            <Input
              id="create-client-postal-code"
              name="postalCode"
              label="Postal Code *"
              placeholder="e.g., 238274"
              value={form.postalCode}
              onChange={handleChange}
              error={errors.postalCode}
              aria-label="Client postal code"
            />
          </div>

          <div className="flex flex-wrap justify-end gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={handleClose} disabled={loading}>
              Cancel
            </Button>
            <Button type="submit" loading={loading} disabled={!isFormValid}>
              Create Client
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}

export default CreateClientModal;
