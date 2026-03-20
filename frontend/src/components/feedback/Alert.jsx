const toneStyles = {
  info: 'border-crm-primary/40 bg-crm-primary/10 text-blue-200',
  success: 'border-crm-success/40 bg-crm-success/10 text-green-200',
  warning: 'border-crm-warning/40 bg-crm-warning/10 text-amber-200',
  danger: 'border-crm-danger/40 bg-crm-danger/10 text-rose-200',
};

function Alert({ tone = 'info', title, message }) {
  if (!message) {
    return null;
  }

  return (
    <div className={`rounded-md border px-3 py-2 text-sm ${toneStyles[tone]}`} role="alert">
      {title ? <p className="font-semibold">{title}</p> : null}
      <p className="whitespace-pre-line">{message}</p>
    </div>
  );
}

export default Alert;
