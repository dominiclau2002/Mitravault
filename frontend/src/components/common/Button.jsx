import Spinner from '../feedback/Spinner';

const baseStyles =
  'inline-flex items-center justify-center gap-2 rounded-lg border text-sm font-medium transition-all duration-200 focus:outline-none focus:ring-2 focus:ring-white/40 disabled:cursor-not-allowed disabled:opacity-60';

const variantStyles = {
  primary: 'border-crm-text bg-crm-text text-crm-bg font-semibold shadow-sm hover:bg-white hover:border-white',
  secondary: 'border-crm-border bg-crm-surfaceAlt text-crm-text hover:bg-crm-surface hover:border-crm-textMuted/50',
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
