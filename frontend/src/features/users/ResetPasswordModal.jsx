import { useState } from 'react';
import Modal from '../../components/common/Modal';
import Alert from '../../components/feedback/Alert';
import { USE_MOCK } from '../../config/env';

function ResetPasswordModal({ user, isOpen, onClose, onConfirm, loading }) {
  const [result, setResult] = useState(null);

  const handleConfirm = async () => {
    const response = await onConfirm();
    setResult(response);
  };

  const handleClose = () => {
    setResult(null);
    onClose();
  };

  return (
    <Modal
      isOpen={isOpen}
      title="Reset Password"
      description={
        result
          ? null
          : USE_MOCK
            ? `Reset password for ${user?.email || 'user'}. A temporary password will be generated.`
            : `Send a password reset email to ${user?.email || 'user'}? They will receive a link to set a new password.`
      }
      confirmLabel={result ? 'Done' : 'Reset'}
      onCancel={result ? handleClose : handleClose}
      onConfirm={result ? handleClose : handleConfirm}
      isLoading={loading}
    >
      <div className="space-y-3">
        {result ? (
          <Alert
            tone="success"
            title="Password reset successful"
            message={
              USE_MOCK
                ? `Temporary password: ${result.temporaryPassword}`
                : `Password reset email sent to ${user?.email}.`
            }
          />
        ) : null}
      </div>
    </Modal>
  );
}

export default ResetPasswordModal;
