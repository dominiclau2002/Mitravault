import { useEffect, useRef, useState } from 'react';
import Input from '../../components/common/Input';
import Button from '../../components/common/Button';

const OPERATION_OPTIONS = [
  { label: 'All', value: 'ALL' },
  { label: 'Create', value: 'CREATE' },
  { label: 'Read', value: 'READ' },
  { label: 'Update', value: 'UPDATE' },
  { label: 'Delete', value: 'DELETE' },
];

const describeOperations = (values) => {
  if (!Array.isArray(values) || values.length === 0) {
    return 'All';
  }
  return values
    .map((value) => OPERATION_OPTIONS.find((opt) => opt.value === value)?.label || value)
    .join(', ');
};

function OperationMultiSelect({ id, label, values, onChange }) {
  const [isOpen, setIsOpen] = useState(false);
  const containerRef = useRef(null);

  useEffect(() => {
    function handleClickOutside(event) {
      if (containerRef.current && !containerRef.current.contains(event.target)) {
        setIsOpen(false);
      }
    }

    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, []);

  const normalized = Array.isArray(values) ? values : [];
  const summary = describeOperations(normalized);

  const toggle = (value) => {
    if (value === 'ALL') {
      onChange([]);
      return;
    }

    if (normalized.includes(value)) {
      onChange(normalized.filter((item) => item !== value));
      return;
    }

    onChange([...normalized, value]);
  };

  const isAll = normalized.length === 0;

  return (
    <div className="relative space-y-1" ref={containerRef}>
      {label ? (
        <label htmlFor={id} className="block text-sm font-medium text-crm-text">
          {label}
        </label>
      ) : null}

      <div
        role="button"
        aria-haspopup="listbox"
        aria-expanded={isOpen}
        aria-controls={id ? `${id}-options` : undefined}
        className={`group flex w-full cursor-pointer items-center justify-between rounded-lg border bg-gradient-to-b from-crm-surface to-crm-surfaceAlt/50 px-3 py-2.5 text-sm text-crm-text shadow-[inset_0_1px_0_rgba(255,255,255,0.05)] transition-all duration-150 focus-within:outline-none focus-within:ring-2 ${
          isOpen
            ? 'border-crm-primary ring-2 ring-crm-primary/45'
            : 'border-crm-border hover:border-crm-primary/55 focus-within:border-crm-primary focus-within:ring-crm-primary/60'
        }`}
        onClick={() => setIsOpen((previous) => !previous)}
        tabIndex={0}
        onKeyDown={(event) => {
          if (event.key === 'Enter' || event.key === ' ') {
            event.preventDefault();
            setIsOpen((previous) => !previous);
          }

          if (event.key === 'Escape') {
            setIsOpen(false);
          }
        }}
      >
        <span className={summary ? 'font-medium text-crm-text' : 'text-crm-textMuted'}>{summary || 'Select...'}</span>

        <span
          className={`inline-flex h-6 w-6 items-center justify-center rounded-md border bg-crm-surfaceAlt/80 text-crm-textMuted transition-all duration-150 ${
            isOpen ? 'border-crm-primary/50 text-crm-primary' : 'border-crm-border/80 group-hover:border-crm-primary/45 group-hover:text-crm-text'
          }`}
        >
          <svg
            className={`h-3.5 w-3.5 transition-transform duration-200 ${isOpen ? 'rotate-180' : ''}`}
            fill="none"
            viewBox="0 0 24 24"
            stroke="currentColor"
            aria-hidden="true"
          >
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M19 9l-7 7-7-7" />
          </svg>
        </span>
      </div>

      {isOpen ? (
        <div className="absolute z-50 mt-2 w-full overflow-hidden rounded-xl border border-crm-border/90 bg-crm-surface/95 p-1 shadow-[0_18px_32px_rgba(0,0,0,0.45)] backdrop-blur">
          <ul id={id ? `${id}-options` : undefined} role="listbox" className="max-h-64 overflow-auto p-1">
            {OPERATION_OPTIONS.map((option) => {
              const selected = option.value === 'ALL' ? isAll : normalized.includes(option.value);

              return (
                <li
                  key={option.value}
                  role="option"
                  aria-selected={selected}
                  className={`flex cursor-pointer items-center justify-between rounded-lg border px-3 py-2 text-sm transition-all duration-150 ${
                    selected ? 'border-crm-primary/45 bg-crm-primary/20 font-medium text-crm-text' : 'border-transparent text-crm-text hover:border-crm-border/80 hover:bg-crm-surfaceAlt/85'
                  }`}
                  onClick={() => toggle(option.value)}
                >
                  <span>{option.label}</span>
                  {selected ? (
                    <svg aria-hidden="true" viewBox="0 0 16 16" className="h-4 w-4 stroke-crm-primary" fill="none" xmlns="http://www.w3.org/2000/svg">
                      <path d="M3 8.5L6.5 12L13 5.5" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
                    </svg>
                  ) : null}
                </li>
              );
            })}
          </ul>
        </div>
      ) : null}
    </div>
  );
}

function ActivityFilters({ filters, onFilterChange, onReset, pendingChanges = false, showAgentId = false }) {
  return (
    <div className="rounded-panel border border-crm-border bg-crm-surface p-4">
      <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
        <OperationMultiSelect
          id="activity-operation"
          label="Operation"
          values={filters.operations}
          onChange={(next) => onFilterChange('operations', next)}
        />
        {showAgentId ? (
          <Input
            id="activity-agent-id"
            label="Agent ID"
            value={filters.agentId}
            onChange={(event) => onFilterChange('agentId', event.target.value)}
            placeholder="e.g. 59da35cc-..."
            aria-label="Filter by agent id"
          />
        ) : null}
        <Input
          id="activity-date-from"
          label="Date From"
          type="date"
          value={filters.dateFrom}
          onChange={(event) => onFilterChange('dateFrom', event.target.value)}
          aria-label="Filter date from"
        />
        <Input
          id="activity-time-from"
          label="Time From"
          type="time"
          value={filters.timeFrom}
          onChange={(event) => onFilterChange('timeFrom', event.target.value)}
          aria-label="Filter time from"
        />
        <Input
          id="activity-date-to"
          label="Date To"
          type="date"
          value={filters.dateTo}
          onChange={(event) => onFilterChange('dateTo', event.target.value)}
          aria-label="Filter date to"
        />
        <Input
          id="activity-time-to"
          label="Time To"
          type="time"
          value={filters.timeTo}
          onChange={(event) => onFilterChange('timeTo', event.target.value)}
          aria-label="Filter time to"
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

export default ActivityFilters;

