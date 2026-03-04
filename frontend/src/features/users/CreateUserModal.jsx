import { useMemo, useState } from 'react';
import Modal from '../../components/common/Modal';
import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import { ROLES } from '../../config/roles';
import { isIntegerId, isRequired, isValidEmail } from '../../utils/validators';

const defaultForm = {
  id: '',
  firstName: '',
  lastName: '',
  email: '',
  role: ROLES.AGENT,
};

function CreateUserModal({ isOpen, onClose, onSubmit, loading }) {
  const [form, setForm] = useState(defaultForm);
  const [errors, setErrors] = useState({});

  const isFormValid = useMemo(
    () =>
      isIntegerId(form.id) &&
      isRequired(form.firstName) &&
      isRequired(form.lastName) &&
      isValidEmail(form.email) &&
      Boolean(form.role),
    [form]
  );

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const validate = () => {
    const nextErrors = {};

    if (!isIntegerId(form.id)) {
      nextErrors.id = 'User ID must be an integer.';
    }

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

  const handleConfirm = async () => {
    if (!validate()) {
      return;
    }

    await onSubmit({
      ...form,
      id: String(Number.parseInt(form.id.trim(), 10)),
      firstName: form.firstName.trim(),
      lastName: form.lastName.trim(),
    });
    setForm(defaultForm);
    setErrors({});
  };

  const handleClose = () => {
    if (loading) {
      return;
    }

    setForm(defaultForm);
    setErrors({});
    onClose();
  };

  return (
    <Modal
      isOpen={isOpen}
      title="Create User"
      description="Create a new CRM user account."
      confirmLabel="Create"
      onCancel={handleClose}
      onConfirm={handleConfirm}
      isLoading={loading}
    >
      <div className="space-y-3">
        <Input
          id="create-user-id"
          label="User ID"
          name="id"
          value={form.id}
          onChange={handleChange}
          error={errors.id}
          helperText="Use whole numbers only (e.g., 4)."
          inputMode="numeric"
          aria-label="Create user ID"
        />
        <Input
          id="create-user-first-name"
          label="First Name"
          name="firstName"
          value={form.firstName}
          onChange={handleChange}
          error={errors.firstName}
          aria-label="Create user first name"
        />
        <Input
          id="create-user-last-name"
          label="Last Name"
          name="lastName"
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
          options={[
            { label: 'Agent', value: ROLES.AGENT },
            { label: 'Admin', value: ROLES.ADMIN },
          ]}
          aria-label="Create user role"
        />
        {!isFormValid ? <p className="text-xs text-crm-textMuted">Complete all fields with valid values.</p> : null}
      </div>
    </Modal>
  );
}

export default CreateUserModal;
