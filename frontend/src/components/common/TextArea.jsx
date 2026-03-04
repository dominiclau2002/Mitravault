function TextArea({
  id,
  label,
  error,
  helperText,
  className = '',
  containerClassName = '',
  rows = 4,
  ...props
}) {
  return (
    <div className={`space-y-1 ${containerClassName}`}>
      {label ? (
        <label htmlFor={id} className="block text-sm font-medium text-crm-text">
          {label}
        </label>
      ) : null}

      <textarea
        id={id}
        rows={rows}
        className={`w-full rounded-md border border-crm-border bg-crm-surface px-3 py-2 text-sm text-crm-text placeholder:text-crm-textMuted/70 focus:border-crm-primary focus:outline-none focus:ring-2 focus:ring-crm-primary/60 ${className}`}
        aria-invalid={Boolean(error)}
        {...props}
      />

      {error ? <p className="text-xs text-crm-danger">{error}</p> : null}
      {!error && helperText ? <p className="text-xs text-crm-textMuted">{helperText}</p> : null}
    </div>
  );
}

export default TextArea;
