import { useMemo, useState } from 'react';

function usePagination(initialPage = 1) {
  const [page, setPage] = useState(initialPage);

  const pagination = useMemo(
    () => ({
      page,
      setPage,
      resetPage: () => setPage(1),
    }),
    [page]
  );

  return pagination;
}

export default usePagination;
