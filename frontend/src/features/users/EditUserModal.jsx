import { useEffect, useMemo, useState } from 'react';
import Modal from '../../components/common/Modal';
import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import { isValidEmail } from '../../utils/validators';
import { ROLES } from '../../config/roles';

function EditUserModal({ user, isOpen, onClose, onSubmit, loading }) {
  const [form, setForm] = useState({ email: '', role: ROLES.AGENT });
  const [errors, setErrors] = useState({});
  const isRootUser = user?.role === ROLES.ROOT;
  const roleOptions = isRootUser
    ? [{ label: 'Root', value: ROLES.ROOT }]
    : [
        { label: 'Agent', value: ROLES.AGENT },
        { label: 'Admin', value: ROLES.ADMIN },
      ];

  useEffect(() => {
    if (user) {
      setForm({ email: user.email, role: user.role });
      setErrors({});
    }
  }, [user]);

  const isFormValid = useMemo(() => isValidEmail(form.email) && Boolean(form.role), [form]);

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const validate = () => {
    const nextErrors = {};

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

    await onSubmit({ ...form });
  };

  return (
    <Modal
      isOpen={isOpen}
      title="Edit User"
      description="Update account role or email."
      confirmLabel="Save"
      onCancel={onClose}
      onConfirm={handleConfirm}
      isLoading={loading}
    >
      <div className="space-y-3">
        <Input
          id="edit-user-email"
          label="Email"
          name="email"
          type="email"
          value={form.email}
          onChange={handleChange}
          error={errors.email}
          aria-label="Edit user email"
        />
        <Select
          id="edit-user-role"
          label="Role"
          name="role"
          value={form.role}
          onChange={handleChange}
          error={errors.role}
          options={roleOptions}
          disabled={isRootUser}
          aria-label="Edit user role"
        />
        {!isFormValid ? <p className="text-xs text-crm-textMuted">Please provide valid values.</p> : null}
      </div>
    </Modal>
  );
}

export default EditUserModal;
