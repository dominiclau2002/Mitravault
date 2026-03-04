import Button from '../common/Button';

function EmptyState({ title, message, actionLabel, onAction }) {
  return (
    <div className="rounded-panel border border-dashed border-crm-border bg-crm-surfaceAlt/40 px-6 py-8 text-center">
      <h3 className="text-lg font-semibold text-crm-text">{title}</h3>
      <p className="mt-2 text-sm text-crm-textMuted">{message}</p>
      {actionLabel && onAction ? (
        <div className="mt-4">
          <Button onClick={onAction}>{actionLabel}</Button>
        </div>
      ) : null}
    </div>
  );
}

export default EmptyState;
