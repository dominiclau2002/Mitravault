import { createContext, useCallback, useContext, useMemo, useState } from 'react';

const DEFAULT_TOAST_DURATION_MS = 5000;

const ToastContext = createContext(null);

function SuccessIcon() {
  return (
    <span className="inline-flex h-6 w-6 items-center justify-center rounded-full bg-emerald-400/20 text-emerald-200">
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
          className="pointer-events-auto rounded-xl border border-emerald-400/30 bg-gradient-to-br from-slate-900/95 to-slate-800/90 p-4 text-slate-100 shadow-[0_14px_36px_rgba(16,185,129,0.2)] backdrop-blur-md animate-toast-in"
          role="status"
          aria-live="polite"
        >
          <div className="flex items-start gap-3">
            <SuccessIcon />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold">Success</p>
              <p className="mt-1 text-sm text-slate-200">{toast.message}</p>
            </div>
            <button
              type="button"
              className="rounded-md border border-slate-600/80 px-2 py-0.5 text-xs text-slate-300 transition-colors hover:border-slate-400 hover:text-white"
              onClick={() => onDismiss(toast.id)}
              aria-label="Dismiss notification"
            >
              X
            </button>
          </div>

          <div className="mt-3 h-1 overflow-hidden rounded-full bg-emerald-950/70">
            <div
              className="h-full bg-gradient-to-r from-emerald-300 to-teal-200 animate-toast-progress"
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

