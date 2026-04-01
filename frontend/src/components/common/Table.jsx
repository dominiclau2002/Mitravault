function Table({ columns, rows, keyField = 'id', emptyState, rowClassName = '' }) {
  return (
    <div className="w-full max-w-full overflow-hidden rounded-panel border border-crm-border bg-transparent">
      <div className="max-w-full overflow-x-auto">
        <table className="min-w-[1100px] divide-y divide-crm-border text-sm [border-collapse:separate] [border-spacing:0]">
          <thead className="bg-transparent">
            <tr>
              {columns.map((column) => (
                <th
                  key={column.key}
                  className={`whitespace-nowrap px-4 py-3 text-left font-medium uppercase tracking-wide text-crm-textMuted ${column.className || ''}`}
                >
                  {column.header}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-crm-border">
            {rows.length === 0 ? (
              <tr>
                <td className="px-4 py-6 text-center text-crm-textMuted" colSpan={columns.length}>
                  {emptyState || 'No records found.'}
                </td>
              </tr>
            ) : (
              rows.map((row) => (
                <tr key={row[keyField]} className={`hover:bg-crm-surfaceAlt/50 ${rowClassName}`}>
                  {columns.map((column) => (
                    <td
                      key={`${row[keyField]}-${column.key}`}
                      className={`whitespace-nowrap px-4 py-3 text-crm-text ${column.cellClassName || ''}`}
                    >
                      {column.render ? column.render(row) : row[column.key]}
                    </td>
                  ))}
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}

export default Table;
