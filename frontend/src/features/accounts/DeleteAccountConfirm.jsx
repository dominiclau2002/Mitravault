import { useEffect, useMemo, useState } from 'react';
import Input from '../../components/common/Input';
import Modal from '../../components/common/Modal';

const DELETE_CONFIRMATION_TEXT = 'DELETE';

function DeleteAccountConfirm({ accountId, isOpen, onClose, onConfirm, loading }) {
  const [confirmationText, setConfirmationText] = useState('');

  useEffect(() => {
    if (!isOpen) {
      setConfirmationText('');
    }
  }, [isOpen]);

  const canConfirmDelete = useMemo(
    () => confirmationText.trim().toUpperCase() === DELETE_CONFIRMATION_TEXT,
    [confirmationText]
  );

  const handleClose = () => {
    setConfirmationText('');
    onClose?.();
  };

  return (
    <Modal
      isOpen={isOpen}
      title="Delete Account"
      description={`You are about to permanently delete account ${accountId || ''}. This action cannot be undone.`}
      confirmLabel="Yes, Delete Account"
      cancelLabel="Keep Account"
      confirmVariant="danger"
      confirmDisabled={!canConfirmDelete}
      onCancel={handleClose}
      onConfirm={onConfirm}
      isLoading={loading}
    >
      <div className="space-y-3">
        <div className="rounded-lg border border-crm-danger/40 bg-crm-danger/10 p-3">
          <p className="text-sm text-crm-text">
            <span className="font-semibold text-crm-danger">Warning:</span> This permanently removes this account
            record from the client profile.
          </p>
        </div>

        <Input
          id="confirm-delete-account"
          label='Type "DELETE" to confirm'
          placeholder="DELETE"
          value={confirmationText}
          onChange={(event) => setConfirmationText(event.target.value)}
          autoComplete="off"
          maxLength={16}
          disabled={loading}
        />
      </div>
    </Modal>
  );
}

export default DeleteAccountConfirm;
