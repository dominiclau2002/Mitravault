function PageShell({ title, subtitle, actions, children }) {
  return (
    <div className="space-y-5 p-4 sm:p-6">
      <header className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h1 className="text-2xl font-semibold text-crm-text">{title}</h1>
          {subtitle ? <p className="mt-1 text-sm text-crm-textMuted">{subtitle}</p> : null}
        </div>
        {actions ? <div className="flex gap-2">{actions}</div> : null}
      </header>
      {children}
    </div>
  );
}

export default PageShell;
