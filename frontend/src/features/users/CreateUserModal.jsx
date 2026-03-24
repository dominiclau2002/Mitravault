import { useEffect, useMemo, useState } from 'react';
import Button from '../../components/common/Button';
import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import Alert from '../../components/feedback/Alert';
import { ROLES } from '../../config/roles';
import { isRequired, isValidEmail } from '../../utils/validators';

const defaultForm = {
  firstName: '',
  lastName: '',
  email: '',
  role: ROLES.AGENT,
};

function CreateUserModal({ isOpen, onClose, onSubmit, loading }) {
  const [form, setForm] = useState(defaultForm);
  const [errors, setErrors] = useState({});
  const [submitError, setSubmitError] = useState('');
  const [submitted, setSubmitted] = useState(false);

  const isFormValid = useMemo(
    () =>
      isRequired(form.firstName) &&
      isRequired(form.lastName) &&
      isValidEmail(form.email) &&
      Boolean(form.role),
    [form]
  );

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
        const nextErrors = {};
        if (!isRequired(nextForm.firstName)) {
          nextErrors.firstName = 'First name is required.';
        }
        if (!isRequired(nextForm.lastName)) {
          nextErrors.lastName = 'Last name is required.';
        }
        if (!isValidEmail(nextForm.email)) {
          nextErrors.email = 'Enter a valid email.';
        }
        if (!nextForm.role) {
          nextErrors.role = 'Role is required.';
        }
        setErrors(nextErrors);
      }

      return nextForm;
    });
  };

  const validate = () => {
    const nextErrors = {};

    if (!isRequired(form.firstName)) {
      nextErrors.firstName = 'First name is required.';
    }

    if (!isRequired(form.lastName)) {
      nextErrors.lastName = 'Last name is required.';
    }

    if (!isValidEmail(form.email)) {
      nextErrors.email = 'Enter a valid email.';
    }

    if (!form.role) {
      nextErrors.role = 'Role is required.';
    }

    setErrors(nextErrors);
    return Object.keys(nextErrors).length === 0;
  };

  const handleConfirm = async (event) => {
    event.preventDefault();
    setSubmitted(true);
    setSubmitError('');

    if (!validate()) {
      return;
    }

    try {
      // TODO(user-service): This create flow must call user-service POST /users when submit is owned here.
      await onSubmit({
        ...form,
        firstName: form.firstName.trim(),
        lastName: form.lastName.trim(),
        email: form.email.trim().toLowerCase(),
      });
      setForm(defaultForm);
      setErrors({});
      setSubmitError('');
      setSubmitted(false);
    } catch (error) {
      setSubmitError(error?.message || 'Failed to create user.');
    }
  };

  const handleClose = () => {
    if (loading) {
      return;
    }

    setForm(defaultForm);
    setErrors({});
    setSubmitError('');
    setSubmitted(false);
    onClose?.();
  };

  if (!isOpen) {
    return null;
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto bg-black/70 p-4 sm:p-8"
      role="dialog"
      aria-modal="true"
      aria-label="Create New User"
      onMouseDown={handleClose}
    >
      <div
        className="w-full max-w-2xl rounded-panel border border-crm-border bg-crm-surface p-5 shadow-panel sm:p-6"
        onMouseDown={(event) => event.stopPropagation()}
      >
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 className="text-3xl font-semibold text-crm-text">Create New User</h2>
            <p className="mt-2 text-sm text-crm-textMuted">
              Fill in the details to create a new user account.
            </p>
          </div>
          <button
            type="button"
            className="inline-flex h-8 w-8 items-center justify-center rounded-full bg-transparent text-crm-textMuted transition-colors hover:bg-crm-primary/20 hover:text-crm-primary"
            onClick={handleClose}
            aria-label="Close create user modal"
          >
            <svg className="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
              <path
                strokeLinecap="round"
                strokeLinejoin="round"
                strokeWidth={2}
                d="M6 18L18 6M6 6l12 12"
              />
            </svg>
          </button>
        </div>

        <form className="mt-6 space-y-4" onSubmit={handleConfirm} noValidate>
          <Alert tone="danger" title="Unable to create user" message={submitError} />

          <Input
            id="create-user-first-name"
            label="First Name"
            name="firstName"
            placeholder="e.g., John"
            value={form.firstName}
            onChange={handleChange}
            error={errors.firstName}
            aria-label="Create user first name"
          />
          <Input
            id="create-user-last-name"
            label="Last Name"
            name="lastName"
            placeholder="e.g., Doe"
            value={form.lastName}
            onChange={handleChange}
            error={errors.lastName}
            aria-label="Create user last name"
          />
          <Input
            id="create-user-email"
            label="Email"
            name="email"
            type="email"
            placeholder="e.g., john.doe@example.com"
            value={form.email}
            onChange={handleChange}
            error={errors.email}
            aria-label="Create user email"
          />
          <Select
            id="create-user-role"
            label="Role"
            name="role"
            value={form.role}
            onChange={handleChange}
            error={errors.role}
            // TODO(authz): Only root admin should be allowed to select ADMIN.
            // Non-root admins can only create AGENT users.
            options={[
              { label: 'Agent', value: ROLES.AGENT },
              { label: 'Admin', value: ROLES.ADMIN },
            ]}
            aria-label="Create user role"
          />
          {!isFormValid ? (
            <p className="text-xs text-crm-textMuted">Complete all fields with valid values.</p>
          ) : null}

          <div className="flex flex-wrap justify-end gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={handleClose} disabled={loading}>
              Cancel
            </Button>
            <Button type="submit" loading={loading}>
              Create User
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}

export default CreateUserModal;
