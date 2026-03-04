import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import Button from '../../components/common/Button';
import { TRANSACTION_TYPES } from '../../utils/constants';

function TransactionFilters({ filters, onFilterChange, onApply, onReset }) {
  return (
    <div className="rounded-panel border border-crm-border bg-crm-surface p-4">
      <div className="grid gap-3 md:grid-cols-3 lg:grid-cols-6">
        <Input
          id="tx-account-id"
          label="Account ID"
          value={filters.accountId}
          onChange={(event) => onFilterChange('accountId', event.target.value)}
          placeholder="a-1"
          aria-label="Filter account id"
        />
        <Select
          id="tx-type"
          label="Type"
          value={filters.type}
          onChange={(event) => onFilterChange('type', event.target.value)}
          options={[{ label: 'All', value: 'all' }, ...TRANSACTION_TYPES.map((type) => ({ label: type, value: type }))]}
          aria-label="Filter transaction type"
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
      </div>

      <div className="mt-4 flex justify-end gap-2">
        <Button variant="ghost" onClick={onReset}>
          Reset
        </Button>
        <Button onClick={onApply}>Apply Filters</Button>
      </div>
    </div>
  );
}

export default TransactionFilters;
