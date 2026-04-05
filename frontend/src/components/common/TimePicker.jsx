import { useEffect, useMemo, useRef, useState } from 'react';

const HOURS = Array.from({ length: 12 }, (_, index) => String(index + 1).padStart(2, '0'));
const MINUTES = Array.from({ length: 60 }, (_, index) => String(index).padStart(2, '0'));
const PERIODS = ['am', 'pm'];

const getNowParts = () => {
  const now = new Date();
  const hours24 = now.getHours();
  const hour12 = hours24 % 12 === 0 ? 12 : hours24 % 12;

  return {
    hour: String(hour12).padStart(2, '0'),
    minute: String(now.getMinutes()).padStart(2, '0'),
    period: hours24 >= 12 ? 'pm' : 'am',
  };
};

const parseTimeValue = (value) => {
  if (typeof value !== 'string') {
    return null;
  }

  const match = value.match(/^([01]\d|2[0-3]):([0-5]\d)$/);
  if (!match) {
    return null;
  }

  const hour24 = Number(match[1]);
  const minute = match[2];

  return {
    hour: String(hour24 % 12 === 0 ? 12 : hour24 % 12).padStart(2, '0'),
    minute,
    period: hour24 >= 12 ? 'pm' : 'am',
  };
};

const to24HourValue = ({ hour, minute, period }) => {
  const normalizedHour = Number(hour);
  const normalizedMinute = String(minute).padStart(2, '0');

  let hour24 = normalizedHour % 12;
  if (period === 'pm') {
    hour24 += 12;
  }

  return `${String(hour24).padStart(2, '0')}:${normalizedMinute}`;
};

function PickerColumn({ label, options, selected, onSelect, listRef }) {
  return (
    <div className="rounded-lg border border-crm-border/80 bg-crm-bg/35 p-1">
      <p className="px-1 pb-1 text-[11px] font-semibold uppercase tracking-wide text-crm-textMuted">{label}</p>

      <div ref={listRef} className="max-h-44 space-y-1 overflow-y-auto pr-0.5">
        {options.map((option) => {
          const isSelected = option === selected;
          return (
            <button
              key={option}
              type="button"
              data-value={option}
              onClick={() => onSelect(option)}
              className={`flex w-full items-center justify-center rounded-md border px-2 py-1.5 text-sm transition-colors ${
                isSelected
                  ? 'border-crm-primary/55 bg-crm-primary/25 font-semibold text-crm-text shadow-[inset_0_1px_0_rgba(255,255,255,0.08)]'
                  : 'border-transparent text-crm-textMuted hover:border-crm-border hover:bg-crm-surfaceAlt/85 hover:text-crm-text'
              }`}
            >
              {option}
            </button>
          );
        })}
      </div>
    </div>
  );
}

function TimePicker({
  id,
  name,
  label,
  value,
  onChange,
  error,
  helperText,
  className = '',
  containerClassName = '',
  placeholder = '--:-- --',
  disabled = false,
  readOnly = false,
  ...props
}) {
  const [isOpen, setIsOpen] = useState(false);
  const [draft, setDraft] = useState(() => parseTimeValue(value) || getNowParts());
  const containerRef = useRef(null);
  const hourListRef = useRef(null);
  const minuteListRef = useRef(null);
  const periodListRef = useRef(null);

  const parsedValue = useMemo(() => parseTimeValue(value), [value]);
  const displayValue = parsedValue ? `${parsedValue.hour}:${parsedValue.minute} ${parsedValue.period}` : '';
  const panelId = id ? `${id}-panel` : undefined;

  useEffect(() => {
    if (isOpen) {
      return;
    }
    setDraft(parsedValue || getNowParts());
  }, [isOpen, parsedValue]);

  useEffect(() => {
    const handleClickOutside = (event) => {
      if (containerRef.current && !containerRef.current.contains(event.target)) {
        setIsOpen(false);
      }
    };

    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, []);

  useEffect(() => {
    if (!isOpen) {
      return;
    }

    const scrollSelectedIntoView = (listRef, selected) => {
      const selectedItem = listRef.current?.querySelector(`[data-value="${selected}"]`);
      selectedItem?.scrollIntoView({ block: 'nearest' });
    };

    scrollSelectedIntoView(hourListRef, draft.hour);
    scrollSelectedIntoView(minuteListRef, draft.minute);
    scrollSelectedIntoView(periodListRef, draft.period);
  }, [draft.hour, draft.minute, draft.period, isOpen]);

  const emitChange = (nextParts) => {
    if (!onChange) {
      return;
    }
    onChange({
      target: {
        id,
        name,
        value: to24HourValue(nextParts),
      },
    });
  };

  const updatePart = (key, nextValue) => {
    const nextParts = { ...draft, [key]: nextValue };
    setDraft(nextParts);
    emitChange(nextParts);
  };

  const setNow = () => {
    const nowParts = getNowParts();
    setDraft(nowParts);
    emitChange(nowParts);
    setIsOpen(false);
  };

  const clearValue = () => {
    if (onChange) {
      onChange({
        target: {
          id,
          name,
          value: '',
        },
      });
    }
    setIsOpen(false);
  };

  const toggleOpen = () => {
    if (disabled || readOnly) {
      return;
    }
    if (!isOpen) {
      setDraft(parsedValue || getNowParts());
    }
    setIsOpen((previous) => !previous);
  };

  return (
    <div className={`relative space-y-1 ${containerClassName}`} ref={containerRef}>
      {label ? (
        <label htmlFor={id} className="block text-sm font-medium text-crm-text">
          {label}
        </label>
      ) : null}

      <div
        role="button"
        id={id}
        aria-haspopup="dialog"
        aria-expanded={isOpen}
        aria-controls={isOpen ? panelId : undefined}
        aria-invalid={Boolean(error)}
        aria-disabled={disabled}
        tabIndex={disabled ? -1 : 0}
        className={`group flex w-full items-center justify-between rounded-md border bg-crm-surface px-3 py-2 text-sm transition-all focus-visible:outline-none focus-visible:ring-2 ${
          disabled
            ? 'cursor-not-allowed border-crm-border/70 opacity-60'
            : error
              ? 'cursor-pointer border-crm-danger focus-visible:ring-crm-danger/60'
              : 'cursor-pointer border-crm-border hover:border-crm-primary/55 focus-visible:border-crm-primary focus-visible:ring-crm-primary/60'
        } ${displayValue ? 'text-crm-text' : 'text-crm-textMuted/70'} ${className}`}
        onClick={toggleOpen}
        onKeyDown={(event) => {
          if (event.key === 'Enter' || event.key === ' ') {
            event.preventDefault();
            toggleOpen();
          }
          if (event.key === 'Escape') {
            setIsOpen(false);
          }
        }}
        {...props}
      >
        <span>{displayValue || placeholder}</span>
        <span className="inline-flex h-6 w-6 items-center justify-center rounded-full border border-crm-border/80 text-crm-textMuted transition-colors group-hover:border-crm-primary/45 group-hover:text-crm-text">
          <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" aria-hidden="true">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M12 6v6l4 2" />
            <circle cx="12" cy="12" r="9" strokeWidth={2} />
          </svg>
        </span>
      </div>

      {isOpen ? (
        <div
          id={panelId}
          className="absolute z-50 mt-2 w-full min-w-[19rem] overflow-hidden rounded-xl border border-crm-border/90 bg-gradient-to-b from-crm-surface to-crm-surfaceAlt/75 p-2 shadow-[0_22px_45px_rgba(0,0,0,0.5)] backdrop-blur"
        >
          <div className="grid grid-cols-3 gap-2">
            <PickerColumn
              label="Hour"
              options={HOURS}
              selected={draft.hour}
              onSelect={(nextHour) => updatePart('hour', nextHour)}
              listRef={hourListRef}
            />
            <PickerColumn
              label="Minute"
              options={MINUTES}
              selected={draft.minute}
              onSelect={(nextMinute) => updatePart('minute', nextMinute)}
              listRef={minuteListRef}
            />
            <PickerColumn
              label="Period"
              options={PERIODS}
              selected={draft.period}
              onSelect={(nextPeriod) => updatePart('period', nextPeriod)}
              listRef={periodListRef}
            />
          </div>

          <div className="mt-2 flex items-center justify-between border-t border-crm-border/70 px-1 pt-2">
            <button
              type="button"
              onClick={clearValue}
              className="text-xs font-medium text-crm-textMuted transition-colors hover:text-crm-text"
            >
              Clear
            </button>
            <button
              type="button"
              onClick={setNow}
              className="text-xs font-semibold text-crm-primary transition-colors hover:text-crm-primary/80"
            >
              Set To Now
            </button>
          </div>
        </div>
      ) : null}

      {error ? <p className="text-xs text-crm-danger">{error}</p> : null}
      {!error && helperText ? <p className="text-xs text-crm-textMuted">{helperText}</p> : null}
    </div>
  );
}

export default TimePicker;
