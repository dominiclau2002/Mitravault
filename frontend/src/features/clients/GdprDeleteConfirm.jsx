import { useEffect, useMemo, useState } from 'react';
import Input from '../../components/common/Input';
import Modal from '../../components/common/Modal';

const CONFIRM_TEXT = 'ERASE';

function GdprDeleteConfirm({ clientName, isOpen, onClose, onConfirm, loading }) {
  const [confirmationText, setConfirmationText] = useState('');

  useEffect(() => {
    if (!isOpen) setConfirmationText('');
  }, [isOpen]);

  const canConfirm = useMemo(
    () => confirmationText.trim().toUpperCase() === CONFIRM_TEXT,
    [confirmationText]
  );

  const handleClose = () => {
    setConfirmationText('');
    onClose?.();
  };

  return (
    <Modal
      isOpen={isOpen}
      title="GDPR — Right to be Forgotten"
      description={`Permanently erase all data for ${clientName || 'this client'} across all systems. This cannot be undone.`}
      confirmLabel="Erase All Data"
      cancelLabel="Cancel"
      confirmVariant="danger"
      confirmDisabled={!canConfirm}
      onCancel={handleClose}
      onConfirm={onConfirm}
      isLoading={loading}
    >
      <div className="space-y-3">
        <div className="rounded-lg border border-crm-danger/40 bg-crm-danger/10 p-3 space-y-1">
          <p className="text-sm font-semibold text-crm-danger">This will permanently delete:</p>
          <ul className="text-sm text-crm-text list-disc list-inside space-y-0.5">
            <li>Client profile</li>
            <li>All bank accounts</li>
            <li>All transactions</li>
            <li>All audit logs</li>
          </ul>
        </div>

        <Input
          id="confirm-gdpr-delete"
          label={`Type "${CONFIRM_TEXT}" to confirm`}
          placeholder={CONFIRM_TEXT}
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

export default GdprDeleteConfirm;
