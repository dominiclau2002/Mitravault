import { useEffect, useState } from 'react';
import Button from '../../components/common/Button';
import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import Alert from '../../components/feedback/Alert';
import { hasErrors, isRequired, isValidEmail } from '../../utils/validators';

const defaultForm = {
  firstName: '',
  lastName: '',
  dateOfBirth: '',
  gender: 'prefer not to say',
  email: '',
  phone: '',
  address: '',
  city: '',
  state: '',
  country: '',
  postalCode: '',
};

const genderOptions = [
  { label: 'Prefer Not To Say', value: 'prefer not to say' },
  { label: 'Female', value: 'Female' },
  { label: 'Male', value: 'Male' },
  { label: 'Non-binary', value: 'Non-binary' },
];

const NAME_REGEX = /^[A-Za-z ]{2,50}$/;
const PHONE_DIGITS_REGEX = /^\d{10,15}$/;
const ALLOWED_GENDERS = new Set(['male', 'female', 'non-binary', 'nonbinary', 'prefer not to say']);
const COUNTRY_SUMMARY = 'SG, MY, ID, TH, PH, VN, IN, AU, US, CA, GB';

const countryRules = [
  {
    iso2: 'SG',
    aliases: ['SG', 'Singapore', 'Republic of Singapore'],
    dialingCode: '65',
    phoneMinDigits: 10,
    phoneMaxDigits: 10,
    postalPattern: /^\d{6}$/,
    postalFormatDescription: '6 digits',
  },
  {
    iso2: 'MY',
    aliases: ['MY', 'Malaysia'],
    dialingCode: '60',
    phoneMinDigits: 11,
    phoneMaxDigits: 12,
    postalPattern: /^\d{5}$/,
    postalFormatDescription: '5 digits',
  },
  {
    iso2: 'ID',
    aliases: ['ID', 'Indonesia'],
    dialingCode: '62',
    phoneMinDigits: 11,
    phoneMaxDigits: 13,
    postalPattern: /^\d{5}$/,
    postalFormatDescription: '5 digits',
  },
  {
    iso2: 'TH',
    aliases: ['TH', 'Thailand'],
    dialingCode: '66',
    phoneMinDigits: 11,
    phoneMaxDigits: 11,
    postalPattern: /^\d{5}$/,
    postalFormatDescription: '5 digits',
  },
  {
    iso2: 'PH',
    aliases: ['PH', 'Philippines'],
    dialingCode: '63',
    phoneMinDigits: 12,
    phoneMaxDigits: 13,
    postalPattern: /^\d{4}$/,
    postalFormatDescription: '4 digits',
  },
  {
    iso2: 'VN',
    aliases: ['VN', 'Vietnam'],
    dialingCode: '84',
    phoneMinDigits: 11,
    phoneMaxDigits: 11,
    postalPattern: /^\d{6}$/,
    postalFormatDescription: '6 digits',
  },
  {
    iso2: 'IN',
    aliases: ['IN', 'India'],
    dialingCode: '91',
    phoneMinDigits: 12,
    phoneMaxDigits: 12,
    postalPattern: /^\d{6}$/,
    postalFormatDescription: '6 digits',
  },
  {
    iso2: 'AU',
    aliases: ['AU', 'Australia'],
    dialingCode: '61',
    phoneMinDigits: 11,
    phoneMaxDigits: 11,
    postalPattern: /^\d{4}$/,
    postalFormatDescription: '4 digits',
  },
  {
    iso2: 'US',
    aliases: ['US', 'USA', 'United States', 'United States of America'],
    dialingCode: '1',
    phoneMinDigits: 11,
    phoneMaxDigits: 11,
    postalPattern: /^\d{5}(?:-\d{4})?$/,
    postalFormatDescription: '5 digits or ZIP+4',
  },
  {
    iso2: 'CA',
    aliases: ['CA', 'Canada'],
    dialingCode: '1',
    phoneMinDigits: 11,
    phoneMaxDigits: 11,
    postalPattern: /^[ABCEGHJ-NPRSTVXY]\d[ABCEGHJ-NPRSTV-Z][ -]?\d[ABCEGHJ-NPRSTV-Z]\d$/i,
    postalFormatDescription: 'A1A 1A1',
  },
  {
    iso2: 'GB',
    aliases: ['GB', 'UK', 'United Kingdom', 'Great Britain'],
    dialingCode: '44',
    phoneMinDigits: 11,
    phoneMaxDigits: 12,
    postalPattern:
      /^(GIR\s?0AA|(?:(?:[A-PR-UWYZ][0-9][0-9]?)|(?:[A-PR-UWYZ][A-HK-Y][0-9][0-9]?)|(?:[A-PR-UWYZ][0-9][A-HJKPSTUW])|(?:[A-PR-UWYZ][A-HK-Y][0-9][ABEHMNPRVWXY]))\s?[0-9][ABD-HJLNP-UW-Z]{2})$/i,
    postalFormatDescription: 'UK postcode format (for example SW1A 1AA)',
  },
];

const normalizeCountry = (value) =>
  String(value || '')
    .trim()
    .toUpperCase()
    .replace(/[^A-Z0-9]+/g, ' ')
    .trim();

const resolveCountryRule = (value) => {
  const normalized = normalizeCountry(value);
  if (!normalized) {
    return null;
  }

  return countryRules.find((rule) => rule.aliases.map(normalizeCountry).includes(normalized)) || null;
};

const normalizePhoneDigits = (value) => String(value || '').replace(/\D/g, '');

const calculateAge = (dateOfBirth) => {
  const birthDate = new Date(dateOfBirth);
  if (Number.isNaN(birthDate.getTime())) {
    return null;
  }

  const today = new Date();
  let age = today.getFullYear() - birthDate.getFullYear();
  const monthDelta = today.getMonth() - birthDate.getMonth();
  if (monthDelta < 0 || (monthDelta === 0 && today.getDate() < birthDate.getDate())) {
    age -= 1;
  }

  return age;
};

const validateForm = (form) => {
  const errors = {};
  const firstName = form.firstName.trim();
  const lastName = form.lastName.trim();
  const country = form.country.trim();
  const countryRule = resolveCountryRule(country);
  const phoneDigits = normalizePhoneDigits(form.phone);
  const postalCode = form.postalCode.trim();
  const address = form.address.trim();
  const normalizedGender = String(form.gender || '').trim().toLowerCase();

  if (!isRequired(firstName)) {
    errors.firstName = 'First name is required.';
  } else if (!NAME_REGEX.test(firstName)) {
    errors.firstName = 'First name must be 2-50 letters/spaces only.';
  }

  if (!isRequired(lastName)) {
    errors.lastName = 'Last name is required.';
  } else if (!NAME_REGEX.test(lastName)) {
    errors.lastName = 'Last name must be 2-50 letters/spaces only.';
  }

  if (!isRequired(form.dateOfBirth)) {
    errors.dateOfBirth = 'Date of birth is required.';
  } else {
    const dob = new Date(form.dateOfBirth);
    if (Number.isNaN(dob.getTime()) || dob >= new Date()) {
      errors.dateOfBirth = 'Date of birth must be a valid past date.';
    } else {
      const age = calculateAge(form.dateOfBirth);
      if (age === null || age < 18 || age > 100) {
        errors.dateOfBirth = 'Age must be between 18 and 100.';
      }
    }
  }

  if (!isRequired(form.gender)) {
    errors.gender = 'Gender is required.';
  } else if (!ALLOWED_GENDERS.has(normalizedGender)) {
    errors.gender = 'Gender must be Male, Female, Non-binary, or prefer not to say.';
  }

  if (!isRequired(form.email)) {
    errors.email = 'Email is required.';
  } else if (!isValidEmail(form.email)) {
    errors.email = 'Enter a valid email address.';
  }

  if (!isRequired(country)) {
    errors.country = 'Country is required.';
  } else if (!countryRule) {
    errors.country = `Unsupported country. Supported: ${COUNTRY_SUMMARY}.`;
  }

  if (!isRequired(form.phone)) {
    errors.phone = 'Phone is required.';
  } else if (!PHONE_DIGITS_REGEX.test(phoneDigits)) {
    errors.phone = 'Phone must contain 10-15 digits.';
  } else if (countryRule) {
    if (!phoneDigits.startsWith(countryRule.dialingCode)) {
      errors.phone = `Phone must start with country code ${countryRule.dialingCode} for ${countryRule.iso2}.`;
    } else if (phoneDigits.length < countryRule.phoneMinDigits || phoneDigits.length > countryRule.phoneMaxDigits) {
      errors.phone = `Phone length for ${countryRule.iso2} must be ${countryRule.phoneMinDigits}-${countryRule.phoneMaxDigits} digits.`;
    }
  }

  if (!isRequired(address)) {
    errors.address = 'Address is required.';
  } else if (address.length < 5 || address.length > 100) {
    errors.address = 'Address must be between 5 and 100 characters.';
  }

  if (!isRequired(form.city)) {
    errors.city = 'City is required.';
  }

  if (!isRequired(form.state)) {
    errors.state = 'State is required.';
  }

  if (!isRequired(postalCode)) {
    errors.postalCode = 'Postal code is required.';
  } else if (countryRule && !countryRule.postalPattern.test(postalCode)) {
    errors.postalCode = `Postal code for ${countryRule.iso2} must match ${countryRule.postalFormatDescription}.`;
  }

  return errors;
};

const mapFormToPayload = (form) => ({
  firstName: form.firstName.trim(),
  lastName: form.lastName.trim(),
  dateOfBirth: form.dateOfBirth,
  gender: form.gender,
  email: form.email.trim().toLowerCase(),
  phone: form.phone.trim(),
  address: form.address.trim(),
  city: form.city.trim(),
  state: form.state.trim(),
  country: form.country.trim(),
  postalCode: form.postalCode.trim(),
});

function CreateClientModal({ isOpen, onClose, onSubmit, loading }) {
  const [form, setForm] = useState(defaultForm);
  const [errors, setErrors] = useState({});
  const [submitted, setSubmitted] = useState(false);
  const [submitError, setSubmitError] = useState('');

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

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((previous) => {
      const nextForm = { ...previous, [name]: value };
      if (submitted) {
        setErrors(validateForm(nextForm));
      }
      return nextForm;
    });
  };

  const handleClose = () => {
    if (loading) {
      return;
    }

    setForm(defaultForm);
    setErrors({});
    setSubmitted(false);
    setSubmitError('');
    onClose?.();
  };

  const handleSubmit = async (event) => {
    event.preventDefault();
    setSubmitted(true);
    setSubmitError('');

    const nextErrors = validateForm(form);
    setErrors(nextErrors);
    if (hasErrors(nextErrors)) {
      return;
    }

    try {
      await onSubmit(mapFormToPayload(form));
      setForm(defaultForm);
      setErrors({});
      setSubmitted(false);
      setSubmitError('');
    } catch (error) {
      setSubmitError(error?.message || 'Failed to create client.');
    }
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
            className="inline-flex h-8 w-8 items-center justify-center rounded-full bg-transparent text-crm-textMuted transition-colors hover:bg-crm-primary/20 hover:text-crm-primary"
            onClick={handleClose}
            aria-label="Close create client modal"
          >
            <svg className="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
              <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M6 18L18 6M6 6l12 12" />
            </svg>
          </button>
        </div>

        <form className="mt-6 space-y-4" onSubmit={handleSubmit} noValidate>
          <Alert
            tone="danger"
            title="Unable to create client"
            message={submitError}
          />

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
              name="dateOfBirth"
              type="date"
              label="Date of Birth *"
              placeholder="dd/mm/yyyy"
              value={form.dateOfBirth}
              onChange={handleChange}
              error={errors.dateOfBirth}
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
            <Button type="submit" loading={loading}>
              Create Client
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}

export default CreateClientModal;
