import { useMemo, useState } from 'react';
import Modal from '../../components/common/Modal';
import Input from '../../components/common/Input';
import Alert from '../../components/feedback/Alert';

function ResetPasswordModal({ user, isOpen, onClose, onConfirm, loading }) {
  const [password, setPassword] = useState('');
  const [result, setResult] = useState(null);

  const canSubmit = useMemo(() => password.length === 0 || password.length >= 8, [password]);

  const handleConfirm = async () => {
    if (!canSubmit) {
      return;
    }

    const response = await onConfirm(password || undefined);
    setResult(response);
  };

  const handleClose = () => {
    setPassword('');
    setResult(null);
    onClose();
  };

  return (
    <Modal
      isOpen={isOpen}
      title="Reset Password"
      description={`Reset password for ${user?.email || 'user'}. Leave blank to auto-generate.`}
      confirmLabel="Reset"
      onCancel={handleClose}
      onConfirm={handleConfirm}
      isLoading={loading}
    >
      <div className="space-y-3">
        <Input
          id="reset-password-input"
          label="New Password (Optional)"
          type="password"
          value={password}
          onChange={(event) => setPassword(event.target.value)}
          helperText="If set manually, password must be at least 8 characters."
          error={!canSubmit ? 'Password must be at least 8 characters.' : ''}
          aria-label="New password"
        />
        {result ? (
          <Alert
            tone="success"
            title="Password reset successful"
            message={`Temporary password: ${result.temporaryPassword}`}
          />
        ) : null}
      </div>
    </Modal>
  );
}

export default ResetPasswordModal;
