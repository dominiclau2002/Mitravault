function Spinner({ size = 'md' }) {
  const sizeClass = size === 'sm' ? 'h-4 w-4 border-2' : 'h-7 w-7 border-[3px]';
  return <span className={`inline-block animate-spin rounded-full border-crm-primary border-r-transparent ${sizeClass}`} />;
}

export default Spinner;
