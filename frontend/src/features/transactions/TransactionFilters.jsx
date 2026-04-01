import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import Button from '../../components/common/Button';

const TYPE_OPTIONS = [
  { label: 'All', value: 'all' },
  { label: 'Deposit (D)', value: 'D' },
  { label: 'Withdrawal (W)', value: 'W' },
  { label: 'Credit (C)', value: 'C' },
  { label: 'Transfer (T)', value: 'T' },
];

const STATUS_OPTIONS = [
  { label: 'All', value: 'all' },
  { label: 'Completed', value: 'COMPLETED' },
  { label: 'Pending', value: 'PENDING' },
  { label: 'Failed', value: 'FAILED' },
  { label: 'Approved', value: 'APPROVED' },
  { label: 'Pending Review', value: 'PENDING_REVIEW' },
  { label: 'Rejected', value: 'REJECTED' },
];

const RISK_LEVEL_OPTIONS = [
  { label: 'All', value: 'all' },
  { label: 'Low (0-33)', value: 'low' },
  { label: 'Medium (34-66)', value: 'medium' },
  { label: 'High (67-99)', value: 'high' },
];

function TransactionFilters({ filters, onFilterChange, onReset, pendingChanges = false }) {
  return (
    <div className="rounded-panel border border-crm-border bg-crm-surface p-4">
      <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
        <Input
          id="tx-client-id"
          label="Client ID"
          value={filters.clientId}
          onChange={(event) => onFilterChange('clientId', event.target.value)}
          placeholder="e.g. client-001"
          aria-label="Filter by client id"
        />
        <Select
          id="tx-type"
          label="Type"
          value={filters.type}
          onChange={(event) => onFilterChange('type', event.target.value)}
          options={TYPE_OPTIONS}
          aria-label="Filter transaction type"
        />
        <Select
          id="tx-status"
          label="Status"
          value={filters.status}
          onChange={(event) => onFilterChange('status', event.target.value)}
          options={STATUS_OPTIONS}
          aria-label="Filter transaction status"
        />
        <Select
          id="tx-risk-level"
          label="Risk Level"
          value={filters.riskLevel}
          onChange={(event) => onFilterChange('riskLevel', event.target.value)}
          options={RISK_LEVEL_OPTIONS}
          aria-label="Filter risk level"
        />
        <Input
          id="tx-min-amount"
          label="Min Amount"
          type="number"
          step="0.01"
          value={filters.minAmount}
          onChange={(event) => onFilterChange('minAmount', event.target.value)}
          aria-label="Filter min amount"
        />
        <Input
          id="tx-max-amount"
          label="Max Amount"
          type="number"
          step="0.01"
          value={filters.maxAmount}
          onChange={(event) => onFilterChange('maxAmount', event.target.value)}
          aria-label="Filter max amount"
        />
        <Input
          id="tx-date-from"
          label="Date From"
          type="date"
          value={filters.dateFrom}
          onChange={(event) => onFilterChange('dateFrom', event.target.value)}
          aria-label="Filter date from"
        />
        <Input
          id="tx-date-to"
          label="Date To"
          type="date"
          value={filters.dateTo}
          onChange={(event) => onFilterChange('dateTo', event.target.value)}
          aria-label="Filter date to"
        />
      </div>

      <div className="mt-4 flex flex-wrap items-center justify-end gap-3 border-t border-crm-border/70 pt-3">
        <div className="flex items-center gap-3">
          <span className="text-xs text-crm-textMuted">{pendingChanges ? 'Applying filters...' : 'Filters auto-apply'}</span>
          <Button variant="ghost" size="sm" onClick={onReset}>
            Clear All
          </Button>
        </div>
      </div>
    </div>
  );
}

export default TransactionFilters;
