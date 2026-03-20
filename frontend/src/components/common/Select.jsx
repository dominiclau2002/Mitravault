import { useState, useRef, useEffect } from 'react';

function Select({
  id,
  name,
  label,
  options = [],
  error,
  helperText,
  className = '',
  containerClassName = '',
  value,
  onChange,
  ...props
}) {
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

  const selectedOption = options.find((opt) => String(opt.value) === String(value));

  const handleSelect = (nextValue) => {
    setIsOpen(false);

    if (onChange) {
      onChange({ target: { id, name, value: nextValue } });
    }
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
        aria-haspopup="listbox"
        aria-expanded={isOpen}
        aria-controls={id ? `${id}-options` : undefined}
        className={`group flex w-full cursor-pointer items-center justify-between rounded-lg border bg-gradient-to-b from-crm-surface to-crm-surfaceAlt/50 px-3 py-2.5 text-sm text-crm-text shadow-[inset_0_1px_0_rgba(255,255,255,0.05)] transition-all duration-150 focus-within:outline-none focus-within:ring-2 ${
          error
            ? 'border-crm-danger focus-within:ring-crm-danger/60'
            : isOpen
              ? 'border-crm-primary ring-2 ring-crm-primary/45'
              : 'border-crm-border hover:border-crm-primary/55 focus-within:border-crm-primary focus-within:ring-crm-primary/60'
        } ${className}`}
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
        <span className={selectedOption ? 'font-medium text-crm-text' : 'text-crm-textMuted'}>
          {selectedOption ? selectedOption.label : 'Select...'}
        </span>

        <span
          className={`inline-flex h-6 w-6 items-center justify-center rounded-md border bg-crm-surfaceAlt/80 text-crm-textMuted transition-all duration-150 ${
            isOpen
              ? 'border-crm-primary/50 text-crm-primary'
              : 'border-crm-border/80 group-hover:border-crm-primary/45 group-hover:text-crm-text'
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
            {options.map((option) => {
              const isSelected = String(value) === String(option.value);

              return (
                <li
                  key={option.value}
                  role="option"
                  aria-selected={isSelected}
                  className={`flex cursor-pointer items-center justify-between rounded-lg border px-3 py-2 text-sm transition-all duration-150 ${
                    isSelected
                      ? 'border-crm-primary/45 bg-crm-primary/20 font-medium text-crm-text'
                      : 'border-transparent text-crm-text hover:border-crm-border/80 hover:bg-crm-surfaceAlt/85'
                  }`}
                  onClick={() => handleSelect(option.value)}
                >
                  <span>{option.label}</span>
                  {isSelected ? (
                    <svg
                      aria-hidden="true"
                      viewBox="0 0 16 16"
                      className="h-4 w-4 stroke-crm-primary"
                      fill="none"
                      xmlns="http://www.w3.org/2000/svg"
                    >
                      <path d="M3 8.5L6.5 12L13 5.5" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
                    </svg>
                  ) : null}
                </li>
              );
            })}
          </ul>
        </div>
      ) : null}

      {/* Hidden native select to preserve standard form semantics */}
      <select
        id={id}
        name={name}
        value={value}
        onChange={onChange}
        className="hidden"
        aria-invalid={Boolean(error)}
        {...props}
      >
        {options.map((opt) => (
          <option key={opt.value} value={opt.value}>
            {opt.label}
          </option>
        ))}
      </select>

      {error ? <p className="text-xs text-crm-danger">{error}</p> : null}
      {!error && helperText ? <p className="text-xs text-crm-textMuted">{helperText}</p> : null}
    </div>
  );
}

export default Select;
