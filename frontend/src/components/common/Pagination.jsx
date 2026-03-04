import Button from './Button';

function Pagination({ page, totalItems, pageSize, onPageChange }) {
  const totalPages = Math.max(Math.ceil(totalItems / pageSize), 1);

  if (totalItems <= pageSize) {
    return null;
  }

  const pages = [];
  for (let index = 1; index <= totalPages; index += 1) {
    pages.push(index);
  }

  return (
    <nav className="mt-4 flex flex-wrap items-center justify-between gap-3" aria-label="Pagination">
      <p className="text-sm text-crm-textMuted">
        Page {page} of {totalPages}
      </p>

      <div className="flex items-center gap-2">
        <Button variant="secondary" size="sm" onClick={() => onPageChange(page - 1)} disabled={page <= 1}>
          Previous
        </Button>
        {pages.map((entry) => (
          <button
            key={entry}
            type="button"
            className={`h-8 min-w-8 rounded-md border px-2 text-xs font-medium transition-colors ${
              entry === page
                ? 'border-crm-primary bg-crm-primary text-white'
                : 'border-crm-border bg-crm-surfaceAlt text-crm-text hover:bg-crm-surface'
            }`}
            onClick={() => onPageChange(entry)}
          >
            {entry}
          </button>
        ))}
        <Button
          variant="secondary"
          size="sm"
          onClick={() => onPageChange(page + 1)}
          disabled={page >= totalPages}
        >
          Next
        </Button>
      </div>
    </nav>
  );
}

export default Pagination;
