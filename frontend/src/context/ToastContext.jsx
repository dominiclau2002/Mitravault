import { createContext, useCallback, useContext, useMemo, useState } from 'react';

const DEFAULT_TOAST_DURATION_MS = 5000;

const ToastContext = createContext(null);

function SuccessIcon() {
  return (
    <span className="inline-flex h-6 w-6 items-center justify-center rounded-full border border-crm-success/35 bg-crm-success/15 text-crm-success">
      <svg viewBox="0 0 16 16" className="h-4 w-4 fill-none stroke-current stroke-[2.5]">
        <path d="M3.5 8.5L6.5 11.5L12.5 4.5" />
      </svg>
    </span>
  );
}

function ToastViewport({ toasts, onDismiss }) {
  return (
    <div className="pointer-events-none fixed right-4 top-4 z-[100] flex w-[min(92vw,24rem)] flex-col gap-3">
      {toasts.map((toast) => (
        <div
          key={toast.id}
          className="pointer-events-auto rounded-panel border border-crm-border bg-crm-surface p-4 text-crm-text shadow-panel backdrop-blur-sm animate-toast-in"
          role="status"
          aria-live="polite"
        >
          <div className="flex items-start gap-3">
            <SuccessIcon />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold">Success</p>
              <p className="mt-1 text-sm text-crm-textMuted">{toast.message}</p>
            </div>
            <button
              type="button"
              className="rounded-md border border-crm-border bg-crm-surfaceAlt px-2 py-0.5 text-xs text-crm-textMuted transition-colors hover:border-crm-primary/55 hover:text-crm-text"
              onClick={() => onDismiss(toast.id)}
              aria-label="Dismiss notification"
            >
              X
            </button>
          </div>

          <div className="mt-3 h-1 overflow-hidden rounded-full bg-crm-surfaceAlt">
            <div
              className="h-full bg-crm-primary/75 animate-toast-progress"
              style={{ animationDuration: `${toast.duration}ms` }}
            />
          </div>
        </div>
      ))}
    </div>
  );
}

export function ToastProvider({ children }) {
  const [toasts, setToasts] = useState([]);

  const dismissToast = useCallback((id) => {
    setToasts((current) => current.filter((toast) => toast.id !== id));
  }, []);

  const showSuccess = useCallback(
    (message, { duration = DEFAULT_TOAST_DURATION_MS } = {}) => {
      const id = `toast-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
      const toast = {
        id,
        message,
        duration,
      };

      setToasts((current) => [toast, ...current].slice(0, 4));
      window.setTimeout(() => dismissToast(id), duration);
    },
    [dismissToast]
  );

  const value = useMemo(
    () => ({
      showSuccess,
    }),
    [showSuccess]
  );

  return (
    <ToastContext.Provider value={value}>
      {children}
      <ToastViewport toasts={toasts} onDismiss={dismissToast} />
    </ToastContext.Provider>
  );
}

export const useToast = () => {
  const context = useContext(ToastContext);
  if (!context) {
    throw new Error('useToast must be used within ToastProvider');
  }
  return context;
};
