import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/api';
import type { PublicSettings } from '@/types/api';

/** Public display settings (organisation, currency, due windows). Safe to call unauthenticated. */
export function usePublicSettings() {
  return useQuery({
    queryKey: ['public-settings'],
    queryFn: async () => (await api.get<PublicSettings>('/settings/public')).data,
    staleTime: 5 * 60_000,
  });
}
