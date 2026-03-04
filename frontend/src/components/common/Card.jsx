function Card({ title, subtitle, actions, children, className = '' }) {
  return (
    <section className={`rounded-panel border border-crm-border bg-crm-surface p-4 shadow-panel ${className}`}>
      {title || subtitle || actions ? (
        <header className="mb-4 flex items-start justify-between gap-3">
          <div>
            {title ? <h2 className="text-lg font-semibold text-crm-text">{title}</h2> : null}
            {subtitle ? <p className="mt-1 text-sm text-crm-textMuted">{subtitle}</p> : null}
          </div>
          {actions ? <div>{actions}</div> : null}
        </header>
      ) : null}
      {children}
    </section>
  );
}

export default Card;
