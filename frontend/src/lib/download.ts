import { api, extractFileName } from '@/lib/api';
import { cleanParams } from '@/lib/format';

/** Downloads an authenticated binary response (CSV / PDF export) and triggers a browser save. */
export async function downloadFile(
  path: string,
  params: Record<string, string | number | boolean | null | undefined>,
  fallbackName = 'download',
): Promise<void> {
  const response = await api.get<Blob>(path, {
    params: cleanParams(params),
    responseType: 'blob',
  });
  const disposition = response.headers['content-disposition'] as string | undefined;
  const fileName = extractFileName(disposition, fallbackName);
  const blobUrl = URL.createObjectURL(response.data);
  const link = document.createElement('a');
  link.href = blobUrl;
  link.download = fileName;
  link.rel = 'noopener';
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(blobUrl), 2000);
}

/** Fetches a protected document (e.g. KYC file) as an object URL for inline preview. */
export async function fetchBlobUrl(path: string): Promise<{ url: string; contentType: string; fileName: string }> {
  const response = await api.get<Blob>(path, { responseType: 'blob' });
  const disposition = response.headers['content-disposition'] as string | undefined;
  const contentType = response.headers['content-type'] as string | undefined;
  return {
    url: URL.createObjectURL(response.data),
    contentType: contentType ?? response.data.type ?? 'application/octet-stream',
    fileName: extractFileName(disposition, 'document'),
  };
}
