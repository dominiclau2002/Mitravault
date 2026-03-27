import { formatCurrency, formatDateTime, formatTransactionStatus, formatTransactionType } from '../../utils/formatters';
import Button from '../../components/common/Button';

function TransactionDetailsModal({ transaction, isOpen, onClose }) {
  if (!isOpen || !transaction) {
    return null;
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 px-4"
      role="dialog"
      aria-modal="true"
      aria-label="Transaction details"
    >
      <div className="w-full max-w-xl rounded-panel border border-crm-border bg-crm-surface p-5 shadow-panel">
        <h3 className="text-lg font-semibold text-crm-text">Transaction Details</h3>
        <dl className="mt-4 grid grid-cols-2 gap-3 text-sm">
          <div>
            <dt className="text-crm-textMuted">Transaction ID</dt>
            <dd className="text-crm-text">{transaction.id}</dd>
          </div>
          <div>
            <dt className="text-crm-textMuted">Account ID</dt>
            <dd className="text-crm-text">{transaction.accountId}</dd>
          </div>
          <div>
            <dt className="text-crm-textMuted">Type</dt>
            <dd className="text-crm-text">{formatTransactionType(transaction.type)}</dd>
          </div>
          <div>
            <dt className="text-crm-textMuted">Status</dt>
            <dd className="text-crm-text">{formatTransactionStatus(transaction.status)}</dd>
          </div>
          <div>
            <dt className="text-crm-textMuted">Amount</dt>
            <dd className="text-crm-text">{formatCurrency(transaction.amount, transaction.currency)}</dd>
          </div>
          <div>
            <dt className="text-crm-textMuted">Timestamp</dt>
            <dd className="text-crm-text">{formatDateTime(transaction.timestamp)}</dd>
          </div>
          <div className="col-span-2">
            <dt className="text-crm-textMuted">Description</dt>
            <dd className="text-crm-text">{transaction.description || '-'}</dd>
          </div>
          <div className="col-span-2">
            <dt className="text-crm-textMuted">Counterparty</dt>
            <dd className="text-crm-text">{transaction.counterparty || '-'}</dd>
          </div>
        </dl>

        <div className="mt-6 flex justify-end">
          <Button variant="secondary" onClick={onClose}>
            Close
          </Button>
        </div>
      </div>
    </div>
  );
}

export default TransactionDetailsModal;
