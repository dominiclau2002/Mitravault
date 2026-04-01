import Table from '../../components/common/Table';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import {
  formatCurrency,
  formatDate,
  formatTransactionStatus,
  formatTransactionType,
  formatCountryCode,
  getRiskLevel,
  formatRiskLabel,
  formatSignalLabel,
  parseTriggeredSignals,
} from '../../utils/formatters';

const RISK_STYLES = {
  low: 'bg-emerald-500/15 text-emerald-400 ring-emerald-500/30',
  medium: 'bg-amber-500/15 text-amber-400 ring-amber-500/30',
  high: 'bg-red-500/15 text-red-400 ring-red-500/30',
};

function RiskBadge({ score }) {
  const level = getRiskLevel(score);
  const label = formatRiskLabel(score);
  const style = RISK_STYLES[level];

  return (
    <span className={`inline-flex items-center gap-1.5 rounded-full px-2 py-0.5 text-xs font-semibold ring-1 ring-inset ${style}`}>
      {label}
    </span>
  );
}

function SignalChips({ signals }) {
  const parsed = parseTriggeredSignals(signals);
  if (!parsed.length) return <span className="text-crm-textMuted">-</span>;
  return (
    <div className="flex flex-wrap gap-1">
      {parsed.map((signal) => (
        <span
          key={signal}
          title={signal}
          className="inline-block rounded bg-crm-surfaceAlt px-1.5 py-0.5 text-[10px] font-medium uppercase tracking-wide text-crm-textMuted"
        >
          {formatSignalLabel(signal)}
        </span>
      ))}
    </div>
  );
}

function SortIcon({ active, direction }) {
  const upStrokeClass = active && direction === 'asc' ? 'stroke-crm-primary' : 'stroke-crm-textMuted/70';
  const downStrokeClass = active && direction === 'desc' ? 'stroke-crm-primary' : 'stroke-crm-textMuted/70';

  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 12 12"
      className="h-3.5 w-3.5 fill-none"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
    >
      <path d="M3 4.5L6 1.5L9 4.5" className={upStrokeClass} strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
      <path d="M3 7.5L6 10.5L9 7.5" className={downStrokeClass} strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function TransactionsTable({ transactions, loading, sortBy, sortDirection, onSortChange }) {
  const buildSortableHeader = (label, field) => (
    <button
      type="button"
      className="inline-flex items-center gap-2 text-left transition-colors hover:text-crm-primary"
      onClick={() => {
        if (sortBy === field) {
          onSortChange(field, sortDirection === 'asc' ? 'desc' : 'asc');
          return;
        }
        onSortChange(field, 'asc');
      }}
    >
      <span>{label}</span>
      <SortIcon active={sortBy === field} direction={sortDirection} />
    </button>
  );

  const columns = [
    {
      key: 'transactionId',
      header: 'Transaction ID',
      render: (row) => row.transactionId || row.id || '-',
    },
    { key: 'clientId', header: buildSortableHeader('Client ID', 'clientId'), render: (row) => row.clientId || '-' },
    { key: 'accountId', header: 'Account ID', render: (row) => row.accountId || '-' },
    {
      key: 'type',
      header: buildSortableHeader('Type', 'type'),
      render: (row) => formatTransactionType(row.type),
    },
    {
      key: 'amount',
      header: buildSortableHeader('Amount', 'amount'),
      render: (row) => formatCurrency(row.amount, row.currency),
    },
    {
      key: 'country',
      header: 'Country',
      render: (row) => formatCountryCode(row.country),
    },
    {
      key: 'date',
      header: buildSortableHeader('Date', 'date'),
      render: (row) => formatDate(row.date || row.timestamp),
    },
    {
      key: 'riskScore',
      header: buildSortableHeader('Risk', 'riskScore'),
      render: (row) => <RiskBadge score={row.riskScore} />,
    },
    {
      key: 'triggeredSignals',
      header: 'Signals',
      render: (row) => <SignalChips signals={row.triggeredSignals} />,
    },
    {
      key: 'status',
      header: buildSortableHeader('Status', 'status'),
      render: (row) => formatTransactionStatus(row.status),
    },
  ];

  if (loading) {
    return <SkeletonRows rows={8} columns={10} />;
  }

  return <Table columns={columns} rows={transactions} emptyState="No transactions match the current filters." />;
}

export default TransactionsTable;
