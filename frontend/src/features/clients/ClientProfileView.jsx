import { useEffect, useState } from 'react';
import Button from '../../components/common/Button';
import Input from '../../components/common/Input';
import TextArea from '../../components/common/TextArea';
import Select from '../../components/common/Select';
import useToast from '../../hooks/useToast';
import { formatDate, formatPhone } from '../../utils/formatters';
import { hasErrors, isRequired, isValidEmail } from '../../utils/validators';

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

const validateProfileForm = (form) => {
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

const getVerificationStatusMeta = (status = '') => {
  const normalized = String(status || '').toLowerCase();

  if (normalized === 'not_verified') {
    return { label: 'Not Verified', variant: 'warning' };
  }

  if (normalized === 'verified') {
    return { label: 'Verified', variant: 'success' };
  }

  if (normalized === 'rejected') {
    return { label: 'Rejected', variant: 'danger' };
  }

  if (normalized === 'pending') {
    return { label: 'Pending', variant: 'warning' };
  }

  return { label: 'Not Verified', variant: 'warning' };
};

function ClientProfileView({ client, onSave, onVerify, onSendVerificationEmail, loading }) {
  const { showSuccess } = useToast();
  const [isEditMode, setEditMode] = useState(false);
  const [form, setForm] = useState(buildFormState(client));
  const [errors, setErrors] = useState({});
  const [submitted, setSubmitted] = useState(false);

  useEffect(() => {
    setForm(buildFormState(client));
    setErrors({});
    setSubmitted(false);
  }, [client]);

  if (!client) {
    return null;
  }

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((previous) => {
      const nextForm = { ...previous, [name]: value };
      if (submitted) {
        setErrors(validateProfileForm(nextForm));
      }
      return nextForm;
    });
  };

  const handleSave = async () => {
    setSubmitted(true);
    const nextErrors = validateProfileForm(form);
    setErrors(nextErrors);

    if (hasErrors(nextErrors)) {
      return;
    }

    const saved = await onSave(form);
    setForm(buildFormState(saved));
    setErrors({});
    setSubmitted(false);
    setEditMode(false);
  };

  const cancelEdit = () => {
    setForm(buildFormState(client));
    setErrors({});
    setSubmitted(false);
    setEditMode(false);
  };

  const handleSendVerificationEmail = async () => {
    if (!client?.id || typeof onSendVerificationEmail !== 'function') {
      return;
    }

    showSuccess('Verification email is being sent.');
    await onSendVerificationEmail();
  };

  const verificationStatus = getVerificationStatusMeta(client.verificationStatus);
  const normalizedVerificationStatus = String(client.verificationStatus || '').toLowerCase();
  const shouldShowSendVerificationEmailButton =
    normalizedVerificationStatus === 'not_verified' && typeof onSendVerificationEmail === 'function';
  const canVerifyClient =
    normalizedVerificationStatus === 'pending' && typeof onVerify === 'function';

  return (
    <section>
      <header className="mb-4 flex flex-wrap items-center justify-end gap-3">
        {isEditMode ? (
          <div className="flex gap-2">
            <Button variant="ghost" onClick={cancelEdit}>
              Cancel
            </Button>
            <Button loading={loading} onClick={handleSave}>
              Save
            </Button>
          </div>
        ) : (
          <Button variant="secondary" className="h-10 shrink-0 rounded-full px-5" onClick={() => setEditMode(true)}>
            Edit
          </Button>
        )}
      </header>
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
            <dd className="mt-1 text-sm text-crm-text">{formatPhone(client.phone)}</dd>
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
            <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Verification Status</dt>
            <dd className="mt-1 flex flex-wrap items-center gap-2 text-sm text-crm-text">
              <span>{verificationStatus.label}</span>
              {shouldShowSendVerificationEmailButton ? (
                <Button
                  variant="secondary"
                  className="h-10 shrink-0 rounded-full px-5"
                  loading={loading}
                  onClick={handleSendVerificationEmail}
                >
                  Send Verification Email
                </Button>
              ) : null}
              {canVerifyClient ? (
                <Button
                  variant="secondary"
                  className="h-10 shrink-0 rounded-full px-5"
                  loading={loading}
                  onClick={() => onVerify({ verificationStatus: 'VERIFIED' })}
                >
                  Verify Client
                </Button>
              ) : null}
            </dd>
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
    </section>
  );
}

export default ClientProfileView;
