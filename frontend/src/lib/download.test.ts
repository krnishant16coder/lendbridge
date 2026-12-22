import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '@/lib/api';
import { downloadFile, fetchBlobUrl } from '@/lib/download';

const originalAdapter = api.defaults.adapter;

afterEach(() => {
  api.defaults.adapter = originalAdapter;
  vi.restoreAllMocks();
});

describe('downloadFile', () => {
  it('requests the export as a blob and triggers a browser save using the server file name', async () => {
    let requestedConfig: { params?: unknown; responseType?: unknown } | undefined;
    api.defaults.adapter = async (config) => {
      requestedConfig = config;
      return {
        data: new Blob(['%PDF-1.4'], { type: 'application/pdf' }),
        status: 200,
        statusText: 'OK',
        headers: { 'content-disposition': "attachment; filename*=UTF-8''overview-20260305.pdf" },
        config,
      };
    };
    const createObjectURL = vi.fn(() => 'blob:lendbridge-1');
    const revokeObjectURL = vi.fn();
    Object.defineProperty(URL, 'createObjectURL', { configurable: true, writable: true, value: createObjectURL });
    Object.defineProperty(URL, 'revokeObjectURL', { configurable: true, writable: true, value: revokeObjectURL });
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);

    await downloadFile('/admin/reports/overview', { format: 'pdf', from: '2026-03-01', to: '2026-03-31', empty: '' }, 'fallback.pdf');

    expect(requestedConfig?.responseType).toBe('blob');
    expect(requestedConfig?.params).toEqual({ format: 'pdf', from: '2026-03-01', to: '2026-03-31' });
    expect(createObjectURL).toHaveBeenCalledTimes(1);
    expect(clickSpy).toHaveBeenCalledTimes(1);
    const anchor = clickSpy.mock.instances[0] as unknown as HTMLAnchorElement;
    expect(anchor.download).toBe('overview-20260305.pdf');
    expect(anchor.href).toContain('blob:lendbridge-1');
    expect(document.querySelectorAll('a[download]')).toHaveLength(0);
  });

  it('uses the fallback file name when the server omits Content-Disposition', async () => {
    api.defaults.adapter = async (config) => ({
      data: new Blob(['a,b']),
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    });
    Object.defineProperty(URL, 'createObjectURL', { configurable: true, writable: true, value: vi.fn(() => 'blob:2') });
    Object.defineProperty(URL, 'revokeObjectURL', { configurable: true, writable: true, value: vi.fn() });
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);

    await downloadFile('/provider/statements', { format: 'csv' }, 'statement.csv');
    const anchor = clickSpy.mock.instances[0] as unknown as HTMLAnchorElement;
    expect(anchor.download).toBe('statement.csv');
  });
});

describe('fetchBlobUrl', () => {
  it('returns an object URL together with content type and file name', async () => {
    api.defaults.adapter = async (config) => ({
      data: new Blob(['%PDF'], { type: 'application/pdf' }),
      status: 200,
      statusText: 'OK',
      headers: {
        'content-disposition': 'attachment; filename="passport.pdf"',
        'content-type': 'application/pdf',
      },
      config,
    });
    Object.defineProperty(URL, 'createObjectURL', { configurable: true, writable: true, value: vi.fn(() => 'blob:doc-1') });

    const result = await fetchBlobUrl('/admin/kyc/7/documents/3');
    expect(result).toEqual({ url: 'blob:doc-1', contentType: 'application/pdf', fileName: 'passport.pdf' });
  });
});
