import { useSyncExternalStore } from 'react';

const query = '(min-width: 1800px) and (min-height: 900px)';

function subscribe(onChange: () => void) {
  const desktop = window.matchMedia(query);
  desktop.addEventListener('change', onChange);
  return () => desktop.removeEventListener('change', onChange);
}

export function useAdminPaymentPageSize() {
  return useSyncExternalStore(subscribe, () => (window.matchMedia(query).matches ? 12 : 10));
}
