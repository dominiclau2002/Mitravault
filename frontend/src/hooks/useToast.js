import { useToast as useToastContext } from '../context/ToastContext';

function useToast() {
  return useToastContext();
}

export default useToast;

