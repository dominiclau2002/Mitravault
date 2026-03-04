const stylesByVariant = {
  neutral: 'bg-crm-surfaceAlt text-crm-text border-crm-border',
  info: 'bg-crm-primary/20 text-crm-primary border-crm-primary/40',
  success: 'bg-crm-success/20 text-green-300 border-crm-success/40',
  warning: 'bg-crm-warning/20 text-amber-300 border-crm-warning/40',
  danger: 'bg-crm-danger/20 text-rose-300 border-crm-danger/40',
};

function Badge({ label, variant = 'neutral' }) {
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2.5 py-1 text-xs font-medium ${stylesByVariant[variant]}`}
    >
      {label}
    </span>
  );
}

export default Badge;
