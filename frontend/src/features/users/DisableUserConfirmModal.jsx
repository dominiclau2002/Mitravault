import Modal from '../../components/common/Modal';

function DisableUserConfirmModal({ user, isOpen, onClose, onConfirm, loading }) {
  return (
    <Modal
      isOpen={isOpen}
      title="Disable User"
      description={`Disable ${user?.email || 'this user'}? The account will no longer be able to log in.`}
      confirmLabel="Disable"
      confirmVariant="danger"
      onCancel={onClose}
      onConfirm={onConfirm}
      isLoading={loading}
    />
  );
}

export default DisableUserConfirmModal;
