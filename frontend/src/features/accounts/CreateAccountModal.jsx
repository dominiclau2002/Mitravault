import { useEffect } from 'react';
import CreateAccountForm from './CreateAccountForm';

function CreateAccountModal({ isOpen, onClose, onSubmit, loading }) {
  useEffect(() => {
    if (!isOpen) {
      return undefined;
    }

    const onKeyDown = (event) => {
      if (event.key === 'Escape' && !loading) {
        onClose?.();
      }
    };

    document.addEventListener('keydown', onKeyDown);
    return () => document.removeEventListener('keydown', onKeyDown);
  }, [isOpen, onClose, loading]);

  if (!isOpen) {
    return null;
  }

  const handleClose = () => {
    if (loading) {
      return;
    }

    onClose?.();
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto bg-black/70 p-4 sm:p-8"
      role="dialog"
      aria-modal="true"
      aria-label="Create New Account"
      onMouseDown={handleClose}
    >
      <div
        className="w-full max-w-2xl rounded-panel border border-crm-border bg-crm-surface p-5 shadow-panel sm:p-6"
        onMouseDown={(event) => event.stopPropagation()}
      >
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 className="text-3xl font-semibold text-crm-text">Create New Account</h2>
            <p className="mt-2 text-sm text-crm-textMuted">
              Provide account details to create a new account for this client.
            </p>
          </div>
          <button
            type="button"
            className="inline-flex h-8 w-8 items-center justify-center rounded-full bg-transparent text-crm-textMuted transition-colors hover:bg-crm-primary/20 hover:text-crm-primary"
            onClick={handleClose}
            aria-label="Close create account modal"
          >
            <svg className="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
              <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M6 18L18 6M6 6l12 12" />
            </svg>
          </button>
        </div>

        <div className="mt-6">
          <CreateAccountForm onSubmit={onSubmit} loading={loading} />
        </div>
      </div>
    </div>
  );
}

export default CreateAccountModal;
