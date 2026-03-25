import { useEffect, useMemo, useState } from 'react';
import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import Button from '../../components/common/Button';

const DATE_PRESETS = [
  { label: 'Any', value: 'any' },
  { label: '7D', value: '7d' },
  { label: '30D', value: '30d' },
  { label: '90D', value: '90d' },
];

const TYPE_OPTIONS = [
  { label: 'All', value: 'all' },
  { label: 'Deposit (D)', value: 'D' },
  { label: 'Withdrawal (W)', value: 'W' },
  { label: 'Credit (C)', value: 'C' },
  { label: 'Transfer (T)', value: 'T' },
];

const toIsoDate = (value) => value.toISOString().slice(0, 10);

const buildPresetRange = (presetValue) => {
  const days = Number.parseInt(presetValue.replace('d', ''), 10);
  if (!Number.isFinite(days) || days <= 0) {
    return { dateFrom: '', dateTo: '' };
  }

  const endDate = new Date();
  const startDate = new Date(endDate);
  startDate.setDate(endDate.getDate() - (days - 1));

  return {
    dateFrom: toIsoDate(startDate),
    dateTo: toIsoDate(endDate),
  };
};

function TransactionFilters({ filters, onFilterChange, onReset, pendingChanges = false }) {
  const hasAdvancedValues = useMemo(
    () => Boolean(filters.dateFrom || filters.dateTo || filters.minAmount || filters.maxAmount),
    [filters.dateFrom, filters.dateTo, filters.minAmount, filters.maxAmount]
  );
  const [showAdvanced, setShowAdvanced] = useState(hasAdvancedValues);

  useEffect(() => {
    if (hasAdvancedValues) {
      setShowAdvanced(true);
    }
  }, [hasAdvancedValues]);

  const handlePresetSelect = (presetValue) => {
    onFilterChange('datePreset', presetValue);

    if (presetValue === 'any') {
      onFilterChange('dateFrom', '');
      onFilterChange('dateTo', '');
      return;
    }

    const range = buildPresetRange(presetValue);
    onFilterChange('dateFrom', range.dateFrom);
    onFilterChange('dateTo', range.dateTo);
  };

  const handleDateChange = (field, value) => {
    onFilterChange(field, value);
    const nextDateFrom = field === 'dateFrom' ? value : filters.dateFrom;
    const nextDateTo = field === 'dateTo' ? value : filters.dateTo;
    if (!nextDateFrom && !nextDateTo) {
      onFilterChange('datePreset', 'any');
      return;
    }
    onFilterChange('datePreset', 'custom');
  };

  return (
    <div className="rounded-panel border border-crm-border bg-crm-surface p-4">
      <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3">
        <Input
          id="tx-search"
          label="Client Name / Client ID / Account ID"
          value={filters.search}
          onChange={(event) => onFilterChange('search', event.target.value)}
          placeholder="e.g. Amelia Tan, client-001, a-1"
          aria-label="Filter client name, client id, or account id"
        />
        <Select
          id="tx-type"
          label="Type"
          value={filters.type}
          onChange={(event) => onFilterChange('type', event.target.value)}
          options={TYPE_OPTIONS}
          aria-label="Filter transaction type"
        />
        <div className="space-y-1">
          <p className="block text-sm font-medium text-crm-text">Date Range</p>
          <div className="flex flex-wrap gap-2">
            {DATE_PRESETS.map((preset) => {
              const isActive = (filters.datePreset || 'any') === preset.value;
              return (
                <button
                  key={preset.value}
                  type="button"
                  onClick={() => handlePresetSelect(preset.value)}
                  className={`rounded-full border px-3 py-1.5 text-xs font-medium transition-all ${
                    isActive
                      ? 'border-crm-primary/60 bg-crm-primary/20 text-crm-text'
                      : 'border-crm-border bg-crm-surfaceAlt text-crm-textMuted hover:border-crm-primary/45 hover:text-crm-text'
                  }`}
                >
                  {preset.label}
                </button>
              );
            })}
          </div>
        </div>
      </div>

      <div className="mt-4 flex flex-wrap items-center justify-between gap-2 border-t border-crm-border/70 pt-3">
        <button
          type="button"
          className="text-sm font-medium text-crm-text hover:text-crm-primary"
          onClick={() => setShowAdvanced((previous) => !previous)}
        >
          {showAdvanced ? 'Hide Advanced Filters' : 'Show Advanced Filters'}
        </button>
        <div className="flex items-center gap-3">
          <span className="text-xs text-crm-textMuted">{pendingChanges ? 'Applying filters...' : 'Filters auto-apply'}</span>
          <Button variant="ghost" size="sm" onClick={onReset}>
            Clear All
          </Button>
        </div>
      </div>

      {showAdvanced ? (
        <div className="mt-3 grid gap-3 md:grid-cols-2 lg:grid-cols-4">
          <Input
            id="tx-date-from"
            label="Date From"
            type="date"
            value={filters.dateFrom}
            onChange={(event) => handleDateChange('dateFrom', event.target.value)}
            aria-label="Filter date from"
          />
          <Input
            id="tx-date-to"
            label="Date To"
            type="date"
            value={filters.dateTo}
            onChange={(event) => handleDateChange('dateTo', event.target.value)}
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
      ) : null}
    </div>
  );
}

export default TransactionFilters;
