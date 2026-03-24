import { useEffect, useMemo, useState } from 'react';
import Input from '../../components/common/Input';
import Modal from '../../components/common/Modal';

const DELETE_CONFIRMATION_TEXT = 'DELETE';

function DeleteClientConfirm({ clientName, isOpen, onClose, onConfirm, loading }) {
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
      title="Delete Client"
      description={`You are about to permanently delete ${clientName || 'this client'}. This action cannot be undone.`}
      confirmLabel="Yes, Delete Client"
      cancelLabel="Keep Client"
      confirmVariant="danger"
      confirmDisabled={!canConfirmDelete}
      onCancel={handleClose}
      onConfirm={onConfirm}
      isLoading={loading}
    >
      <div className="space-y-3">
        <div className="rounded-lg border border-crm-danger/40 bg-crm-danger/10 p-3">
          <p className="text-sm text-crm-text">
            <span className="font-semibold text-crm-danger">Warning:</span> Deleting this client also removes linked
            account records.
          </p>
        </div>

        <Input
          id="confirm-delete-client"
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

export default DeleteClientConfirm;
