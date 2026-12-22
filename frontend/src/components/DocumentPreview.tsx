import { useEffect, useState } from 'react';
import { Download, FileText } from 'lucide-react';
import { downloadFile, fetchBlobUrl } from '@/lib/download';
import { errorMessage } from '@/lib/errors';
import { formatFileSize, titleCase } from '@/lib/format';
import { Alert, Button, Modal, Spinner } from '@/components/ui';
import type { KycDocumentResponse } from '@/types/api';

/** Secure inline preview of a private KYC document (fetched as a blob with auth headers). */
export function DocumentPreviewModal({ doc, onClose }: { doc: KycDocumentResponse | null; onClose: () => void }) {
  const [state, setState] = useState<{ url: string; contentType: string } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!doc) {
      setState(null);
      setError(null);
      return;
    }
    let active = true;
    let objectUrl: string | null = null;
    setLoading(true);
    setError(null);
    setState(null);
    fetchBlobUrl(`/kyc/documents/${doc.id}`)
      .then((result) => {
        if (!active) {
          URL.revokeObjectURL(result.url);
          return;
        }
        objectUrl = result.url;
        setState({ url: result.url, contentType: result.contentType });
      })
      .catch((err) => {
        if (active) setError(errorMessage(err, 'Unable to load this document.'));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
      if (objectUrl) window.setTimeout(() => URL.revokeObjectURL(objectUrl as string), 500);
    };
  }, [doc]);

  if (!doc) return null;

  const isImage = (state?.contentType ?? doc.contentType).startsWith('image/');
  const isPdf = (state?.contentType ?? doc.contentType) === 'application/pdf';

  return (
    <Modal
      open={Boolean(doc)}
      onClose={onClose}
      title={doc.originalFileName}
      description={`${titleCase(doc.documentType ?? 'Document')} · ${formatFileSize(doc.fileSize)}`}
      size="xl"
      footer={
        <>
          <Button
            variant="outline"
            icon={Download}
            onClick={() => downloadFile(`/kyc/documents/${doc.id}`, {}, doc.originalFileName).catch(() => undefined)}
          >
            Download
          </Button>
          <Button onClick={onClose}>Close</Button>
        </>
      }
    >
      <div className="overflow-hidden rounded-xl border border-slate-200 bg-slate-100">
        {loading ? (
          <div className="flex h-[60vh] items-center justify-center gap-2 text-sm text-slate-500">
            <Spinner /> Loading secure document…
          </div>
        ) : error ? (
          <div className="p-6"><Alert variant="danger">{error}</Alert></div>
        ) : state && isImage ? (
          <img src={state.url} alt={doc.originalFileName} className="mx-auto max-h-[68vh] object-contain" />
        ) : state && isPdf ? (
          <iframe src={state.url} title={doc.originalFileName} className="h-[68vh] w-full bg-white" />
        ) : (
          <div className="flex h-60 flex-col items-center justify-center gap-2 text-sm text-slate-500">
            <FileText className="h-8 w-8 text-slate-400" aria-hidden />
            Preview is not available for this file type. Use Download to open it.
          </div>
        )}
      </div>
    </Modal>
  );
}
