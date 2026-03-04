import Modal from '../../components/common/Modal';

function DeleteClientConfirm({ clientName, isOpen, onClose, onConfirm, loading }) {
  return (
    <Modal
      isOpen={isOpen}
      title="Delete Client"
      description={`Delete ${clientName || 'this client'}? This action is irreversible and removes related accounts.`}
      confirmLabel="Delete"
      confirmVariant="danger"
      onCancel={onClose}
      onConfirm={onConfirm}
      isLoading={loading}
    />
  );
}

export default DeleteClientConfirm;
