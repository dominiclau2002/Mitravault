import { PASSWORD_MIN_LENGTH } from './constants';

const SG_NRIC_REGEX = /^[STFGM]\d{7}[A-Z]$/;
const SIMPLE_PHONE_REGEX = /^\+?[0-9\-\s]{8,20}$/;

export const isRequired = (value) =>
  value !== null && value !== undefined && String(value).trim().length > 0;

export const isValidEmail = (value) => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(String(value || '').trim());
export const isIntegerId = (value) => /^\d+$/.test(String(value || '').trim());

export const isValidPassword = (value, minLength = PASSWORD_MIN_LENGTH) =>
  String(value || '').length >= minLength;

export const isValidNric = (value, regex = SG_NRIC_REGEX) => regex.test(String(value || '').trim().toUpperCase());

export const isValidPhone = (value, regex = SIMPLE_PHONE_REGEX) =>
  regex.test(String(value || '').trim());

export const validateLoginPayload = ({ email, password }) => {
  const errors = {};

  if (!isRequired(email)) {
    errors.email = 'Email is required.';
  } else if (!isValidEmail(email)) {
    errors.email = 'Enter a valid email address.';
  }

  if (!isRequired(password)) {
    errors.password = 'Password is required.';
  } else if (!isValidPassword(password)) {
    errors.password = `Password must be at least ${PASSWORD_MIN_LENGTH} characters.`;
  }

  return errors;
};

export const validateClientPayload = (payload) => {
  const errors = {};

  if (!isRequired(payload.fullName)) {
    errors.fullName = 'Full name is required.';
  }

  if (!isRequired(payload.nric)) {
    errors.nric = 'NRIC is required.';
  } else if (!isValidNric(payload.nric)) {
    errors.nric = 'Enter a valid NRIC (e.g., S1234567A).';
  }

  if (!isRequired(payload.email)) {
    errors.email = 'Email is required.';
  } else if (!isValidEmail(payload.email)) {
    errors.email = 'Enter a valid email address.';
  }

  if (!isRequired(payload.phone)) {
    errors.phone = 'Phone is required.';
  } else if (!isValidPhone(payload.phone)) {
    errors.phone = 'Enter a valid phone number.';
  }

  if (!isRequired(payload.address)) {
    errors.address = 'Address is required.';
  }

  if (!isRequired(payload.dob)) {
    errors.dob = 'Date of birth is required.';
  }

  return errors;
};

export const hasErrors = (errors) => Object.keys(errors).length > 0;
