import Spinner from '../feedback/Spinner';

const baseStyles =
  'inline-flex items-center justify-center gap-2 rounded-md border text-sm font-medium transition-colors focus:outline-none focus:ring-2 focus:ring-crm-primary/70 disabled:cursor-not-allowed disabled:opacity-60';

const variantStyles = {
  primary: 'border-crm-primary bg-crm-primary text-white hover:bg-crm-primaryMuted',
  secondary: 'border-crm-border bg-crm-surfaceAlt text-crm-text hover:bg-crm-surface',
  danger: 'border-crm-danger bg-crm-danger text-white hover:opacity-90',
  ghost: 'border-transparent bg-transparent text-crm-textMuted hover:bg-crm-surfaceAlt hover:text-crm-text',
};

const sizeStyles = {
  sm: 'h-8 px-3',
  md: 'h-10 px-4',
  lg: 'h-11 px-5',
};

function Button({
  type = 'button',
  variant = 'primary',
  size = 'md',
  className = '',
  loading = false,
  disabled = false,
  children,
  ...props
}) {
  const classes = `${baseStyles} ${variantStyles[variant]} ${sizeStyles[size]} ${className}`;

  return (
    <button type={type} className={classes} disabled={disabled || loading} {...props}>
      {loading ? <Spinner size="sm" /> : null}
      {children}
    </button>
  );
}

export default Button;
