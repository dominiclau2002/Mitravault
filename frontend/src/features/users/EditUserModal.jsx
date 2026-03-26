import { useEffect, useMemo, useState } from 'react';
import Modal from '../../components/common/Modal';
import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import { isRequired } from '../../utils/validators';
import { ROLES } from '../../config/roles';
import useAuth from '../../hooks/useAuth';

function EditUserModal({ user, isOpen, onClose, onSubmit, loading }) {
  const { role: callerRole } = useAuth();
  const [form, setForm] = useState({ firstName: '', lastName: '', role: ROLES.AGENT });
  const [errors, setErrors] = useState({});
  const isRootUser = user?.role === ROLES.ROOT;
  // Only ROOT_ADMIN can change roles; regular ADMIN can only edit name fields
  const canChangeRole = callerRole === ROLES.ROOT && !isRootUser;
  const roleOptions = isRootUser
    ? [{ label: 'Root', value: ROLES.ROOT }]
    : [
        { label: 'Agent', value: ROLES.AGENT },
        { label: 'Admin', value: ROLES.ADMIN },
      ];

  useEffect(() => {
    if (user) {
      setForm({ firstName: user.firstName || '', lastName: user.lastName || '', role: user.role });
      setErrors({});
    }
  }, [user]);

  const isFormValid = useMemo(
    () => isRequired(form.firstName) && isRequired(form.lastName) && Boolean(form.role),
    [form]
  );

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const validate = () => {
    const nextErrors = {};

    if (!isRequired(form.firstName)) {
      nextErrors.firstName = 'First name is required.';
    }

    if (!isRequired(form.lastName)) {
      nextErrors.lastName = 'Last name is required.';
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
      firstName: form.firstName.trim(),
      lastName: form.lastName.trim(),
      role: form.role,
    });
  };

  return (
    <Modal
      isOpen={isOpen}
      title="Edit User"
      description="Update account name or role."
      confirmLabel="Save"
      onCancel={onClose}
      onConfirm={handleConfirm}
      isLoading={loading}
    >
      <div className="space-y-3">
        <Input
          id="edit-user-first-name"
          label="First Name"
          name="firstName"
          value={form.firstName}
          onChange={handleChange}
          error={errors.firstName}
          aria-label="Edit user first name"
        />
        <Input
          id="edit-user-last-name"
          label="Last Name"
          name="lastName"
          value={form.lastName}
          onChange={handleChange}
          error={errors.lastName}
          aria-label="Edit user last name"
        />
        {canChangeRole ? (
          <Select
            id="edit-user-role"
            label="Role"
            name="role"
            value={form.role}
            onChange={handleChange}
            error={errors.role}
            options={roleOptions}
            aria-label="Edit user role"
          />
        ) : null}
        {!isFormValid ? <p className="text-xs text-crm-textMuted">Please provide valid values.</p> : null}
      </div>
    </Modal>
  );
}

export default EditUserModal;
