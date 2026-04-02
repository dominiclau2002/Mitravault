import { USE_MOCK } from '../config/env';
import { apiRequest } from './apiClient';
import { simulateLatency } from './mockStore';

export const getXfactorConfig = async () => {
  if (USE_MOCK) {
    await simulateLatency(100, 180);
    return {
      enabled: false,
      message: 'No xfactor features enabled in mock mode.',
    };
  }

  return apiRequest('/api/v1/xfactor/config');
};
