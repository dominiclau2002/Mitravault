import { useState, useRef, useEffect } from 'react';

const MONTHS = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December'
];
const DAYS = ['Su', 'Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa'];

function DatePicker({
  id,
  name,
  label,
  value,
  onChange,
  error,
  helperText,
  className = '',
  containerClassName = '',
  placeholder = 'dd/mm/yyyy',
  ...props
}) {
  const [isOpen, setIsOpen] = useState(false);
  const containerRef = useRef(null);

  const initialDate = value ? new Date(value) : new Date();
  // Ensure valid date on parse, fallback to now if invalid
  const isValidDate = !isNaN(initialDate.getTime());
  const displayDate = isValidDate ? initialDate : new Date();

  const [currentMonth, setCurrentMonth] = useState(displayDate.getMonth());
  const [currentYear, setCurrentYear] = useState(displayDate.getFullYear());

  useEffect(() => {
    function handleClickOutside(event) {
      if (containerRef.current && !containerRef.current.contains(event.target)) {
        setIsOpen(false);
      }
    }
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, []);

  const daysInMonth = new Date(currentYear, currentMonth + 1, 0).getDate();
  const firstDay = new Date(currentYear, currentMonth, 1).getDay();

  const handleDateSelect = (day) => {
    // Month is 0-indexed, but for YYYY-MM-DD we need 1-indexed padded string
    const mm = String(currentMonth + 1).padStart(2, '0');
    const dd = String(day).padStart(2, '0');
    const formatted = `${currentYear}-${mm}-${dd}`;

    if (onChange) {
      // Provide a synthetic event to match standard input[type="date"]
      onChange({ target: { id, name, value: formatted } });
    }
    setIsOpen(false);
  };

  const nextMonth = () => {
    if (currentMonth === 11) {
      setCurrentMonth(0);
      setCurrentYear((prev) => prev + 1);
    } else {
      setCurrentMonth((prev) => prev + 1);
    }
  };

  const prevMonth = () => {
    if (currentMonth === 0) {
      setCurrentMonth(11);
      setCurrentYear((prev) => prev - 1);
    } else {
      setCurrentMonth((prev) => prev - 1);
    }
  };

  const blanks = Array.from({ length: firstDay }, (_, i) => i);
  const monthDays = Array.from({ length: daysInMonth }, (_, i) => i + 1);

  // Correct display formatting DD/MM/YYYY
  let displayValue = '';
  if (value && isValidDate) {
    const d = new Date(value);
    const dd = String(d.getDate()).padStart(2, '0');
    const mm = String(d.getMonth() + 1).padStart(2, '0');
    const yyyy = d.getFullYear();
    displayValue = `${dd}/${mm}/${yyyy}`;
  }

  return (
    <div className={`space-y-1 relative ${containerClassName}`} ref={containerRef}>
      {label ? (
        <label htmlFor={id} className="block text-sm font-medium text-crm-text">
          {label}
        </label>
      ) : null}

      <div
        className={`w-full flex items-center justify-between cursor-pointer rounded-md border text-sm transition-all focus-within:ring-2 focus-within:outline-none ${
          error ? 'border-crm-danger focus-within:ring-crm-danger/60' : 'border-crm-border hover:border-crm-primary/60 focus-within:border-crm-primary focus-within:ring-crm-primary/60'
        } bg-crm-surface px-3 py-2 ${value ? 'text-crm-text' : 'text-crm-textMuted/70'} ${className}`}
        onClick={() => setIsOpen(!isOpen)}
        tabIndex={0}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            setIsOpen(!isOpen);
          }
        }}
        {...props}
      >
        <span>{displayValue || placeholder}</span>
        <svg
          className="h-4 w-4 text-crm-textMuted"
          xmlns="http://www.w3.org/2000/svg"
          fill="none"
          viewBox="0 0 24 24"
          stroke="currentColor"
        >
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M8 7V3m8 4V3m-9 8h10M5 21h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v12a2 2 0 002 2z" />
        </svg>
      </div>

      {isOpen && (
        <div className="absolute z-50 mt-1 w-[280px] rounded-lg border border-crm-border bg-crm-surface p-4 shadow-xl shadow-black/50">
          <div className="mb-4 flex items-center justify-between">
            <button
              type="button"
              onClick={prevMonth}
              className="rounded p-1 text-crm-textMuted transition-colors hover:bg-crm-primary/10 hover:text-crm-primary"
            >
              <svg className="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
                <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M15 19l-7-7 7-7" />
              </svg>
            </button>
            <div className="flex items-center justify-center gap-1 font-semibold text-crm-text">
              <select
                value={currentMonth}
                onChange={(e) => setCurrentMonth(Number(e.target.value))}
                className="cursor-pointer appearance-none bg-transparent p-1 text-center text-crm-text outline-none hover:text-crm-primary focus:text-crm-primary"
                title="Select Month"
              >
                {MONTHS.map((m, idx) => (
                  <option key={m} value={idx} className="bg-crm-surface text-crm-text">
                    {m}
                  </option>
                ))}
              </select>
              <select
                value={currentYear}
                onChange={(e) => setCurrentYear(Number(e.target.value))}
                className="cursor-pointer appearance-none bg-transparent p-1 text-center text-crm-text outline-none hover:text-crm-primary focus:text-crm-primary"
                title="Select Year"
              >
                {Array.from({ length: 150 }, (_, i) => new Date().getFullYear() - 120 + i).map((y) => (
                  <option key={y} value={y} className="bg-crm-surface text-crm-text">
                    {y}
                  </option>
                ))}
              </select>
            </div>
            <button
              type="button"
              onClick={nextMonth}
              className="rounded p-1 text-crm-textMuted transition-colors hover:bg-crm-primary/10 hover:text-crm-primary"
            >
              <svg className="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
                <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M9 5l7 7-7 7" />
              </svg>
            </button>
          </div>

          <div className="mb-2 grid grid-cols-7 gap-1 text-center text-xs font-semibold text-crm-textMuted">
            {DAYS.map((day) => (
              <div key={day}>{day}</div>
            ))}
          </div>

          <div className="grid grid-cols-7 gap-1 text-center">
            {blanks.map((b) => (
              <div key={`blank-${b}`}></div>
            ))}
            {monthDays.map((day) => {
              const dateVal = value ? new Date(value) : null;
              const isSelected =
                dateVal &&
                dateVal.getDate() === day &&
                dateVal.getMonth() === currentMonth &&
                dateVal.getFullYear() === currentYear;

              const today = new Date();
              const isToday =
                today.getDate() === day &&
                today.getMonth() === currentMonth &&
                today.getFullYear() === currentYear;

              let btnClass = 'flex h-8 w-8 items-center justify-center rounded-full text-sm transition-all hover:bg-crm-primary/20 ';
              if (isSelected) {
                btnClass += 'bg-crm-primary font-bold text-white shadow-md shadow-crm-primary/40 focus:outline-none';
              } else if (isToday) {
                btnClass += 'border border-crm-primary/50 font-bold text-crm-primary';
              } else {
                btnClass += 'text-crm-text';
              }

              return (
                <button key={day} type="button" onClick={() => handleDateSelect(day)} className={btnClass}>
                  {day}
                </button>
              );
            })}
          </div>

          <div className="mt-4 flex justify-between border-t border-crm-border/60 pt-3">
            <button
              type="button"
              onClick={() => {
                if (onChange) onChange({ target: { id, name, value: '' } });
                setIsOpen(false);
              }}
              className="text-sm text-crm-textMuted transition-colors hover:text-crm-text"
            >
              Clear
            </button>
            <button
              type="button"
              onClick={() => {
                const now = new Date();
                handleDateSelect(now.getDate());
                setCurrentMonth(now.getMonth());
                setCurrentYear(now.getFullYear());
              }}
              className="font-medium text-sm text-crm-primary transition-colors hover:text-crm-primary/80"
            >
              Today
            </button>
          </div>
        </div>
      )}

      {error ? <p className="text-xs text-crm-danger">{error}</p> : null}
      {!error && helperText ? <p className="text-xs text-crm-textMuted">{helperText}</p> : null}
    </div>
  );
}

export default DatePicker;
