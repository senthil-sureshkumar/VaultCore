import { useEffect } from 'react';

/** Sets the browser tab title for the current page, e.g. "Your accounts · VaultCore". */
export function useDocumentTitle(page: string) {
  useEffect(() => {
    document.title = `${page} · VaultCore`;
    return () => {
      document.title = 'VaultCore';
    };
  }, [page]);
}
