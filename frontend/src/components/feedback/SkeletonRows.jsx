function SkeletonRows({ rows = 4, columns = 5 }) {
  const rowList = Array.from({ length: rows }, (_, index) => `row-${index}`);
  const colList = Array.from({ length: columns }, (_, index) => `col-${index}`);

  return (
    <div className="overflow-hidden rounded-panel border border-crm-border bg-crm-surface p-3">
      <div className="space-y-3">
        {rowList.map((row) => (
          <div key={row} className="grid gap-2" style={{ gridTemplateColumns: `repeat(${columns}, minmax(0, 1fr))` }}>
            {colList.map((column) => (
              <span key={`${row}-${column}`} className="h-4 animate-pulse rounded bg-crm-surfaceAlt" />
            ))}
          </div>
        ))}
      </div>
    </div>
  );
}

export default SkeletonRows;
