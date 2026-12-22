import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  BadgeCheck,
  CalendarClock,
  CheckCircle2,
  Download,
  Eye,
  FileText,
  IdCard,
  ShieldCheck,
  ShieldX,
  XCircle,
} from 'lucide-react';
import { api } from '@/lib/api';
import { downloadFile } from '@/lib/download';
import { cleanParams, formatDate, formatDateTime, formatFileSize, initials, titleCase } from '@/lib/format';
import { errorMessage } from '@/lib/errors';
import { KYC_ID_TYPES } from '@/lib/constants';
import { DocumentPreviewModal } from '@/components/DocumentPreview';
import {
  Alert,
  Button,
  Card,
  DetailItem,
  EmptyState,
  Field,
  Modal,
  PageHeader,
  Pagination,
  Select,
  Spinner,
  StatusBadge,
  TableStateRow,
  Tabs,
  Td,
  Textarea,
  Th,
} from '@/components/ui';
import { useToast } from '@/components/toast';
import type { KycDocumentResponse, KycResponse, KycStatus, PageResponse } from '@/types/api';

export function AdminKycPage() {
  const toast = useToast();
  const queryClient = useQueryClient();
  const [tab, setTab] = useState<'pending' | 'all'>('pending');
  const [status, setStatus] = useState<'' | KycStatus>('');
  const [page, setPage] = useState(0);
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [previewDoc, setPreviewDoc] = useState<KycDocumentResponse | null>(null);
  const [rejectOpen, setRejectOpen] = useState(false);
  const [rejectReason, setRejectReason] = useState('');
  const [actionError, setActionError] = useState<string | null>(null);

  const listQuery = useQuery({
    queryKey: ['admin-kyc', { tab, status, page }],
    queryFn: async () => {
      if (tab === 'pending') {
        const { data } = await api.get<PageResponse<KycResponse>>('/admin/kyc/pending', { params: { page, size: 15 } });
        return data;
      }
      const { data } = await api.get<PageResponse<KycResponse>>('/admin/kyc', {
        params: cleanParams({ status, page, size: 15, sort: 'submittedAt,desc' }),
      });
      return data;
    },
  });

  const detailQuery = useQuery({
    queryKey: ['admin-kyc-detail', selectedId],
    enabled: selectedId !== null,
    queryFn: async () => (await api.get<KycResponse>(`/admin/kyc/${selectedId}`)).data,
  });

  const refresh = () => {
    queryClient.invalidateQueries({ queryKey: ['admin-kyc'] });
    queryClient.invalidateQueries({ queryKey: ['admin-kyc-detail'] });
    queryClient.invalidateQueries({ queryKey: ['admin-dashboard'] });
  };

  const closeReview = () => {
    setSelectedId(null);
    setRejectOpen(false);
    setRejectReason('');
    setActionError(null);
  };

  const approveMutation = useMutation({
    mutationFn: async (id: number) => (await api.patch<KycResponse>(`/admin/kyc/${id}/approve`)).data,
    onSuccess: (updated) => {
      queryClient.setQueryData(['admin-kyc-detail', updated.id], updated);
      refresh();
      toast.success('KYC approved', `${updated.fullName ?? updated.userName ?? 'The account holder'}'s identity has been verified.`);
    },
    onError: (error) => setActionError(errorMessage(error, 'Unable to approve this KYC submission.')),
  });

  const rejectMutation = useMutation({
    mutationFn: async (payload: { id: number; reason: string }) =>
      (await api.patch<KycResponse>(`/admin/kyc/${payload.id}/reject`, { reason: payload.reason })).data,
    onSuccess: (updated) => {
      queryClient.setQueryData(['admin-kyc-detail', updated.id], updated);
      refresh();
      setRejectOpen(false);
      setRejectReason('');
      toast.success('KYC rejected', 'The account holder was notified and can resubmit their details.');
    },
    onError: (error) => setActionError(errorMessage(error, 'Unable to reject this KYC submission.')),
  });

  const list = listQuery.data;
  const detail = detailQuery.data;
  const busy = approveMutation.isPending || rejectMutation.isPending;
  const pendingTotal = tab === 'pending' ? list?.totalElements : undefined;

  return (
    <div>
      <PageHeader
        title="KYC review"
        description="Manually verify identity submissions from Funds Providers and Funds Recipients. Documents are private and access is audited."
      />

      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <Tabs
          value={tab}
          onChange={(value) => {
            setTab(value);
            setPage(0);
            setStatus('');
          }}
          items={[
            { value: 'pending', label: 'Pending review', count: pendingTotal },
            { value: 'all', label: 'All submissions' },
          ]}
        />
        {tab === 'all' ? (
          <Select
            value={status}
            onChange={(event) => {
              setStatus(event.target.value as '' | KycStatus);
              setPage(0);
            }}
            className="w-48"
            aria-label="Filter by KYC status"
          >
            <option value="">All statuses</option>
            <option value="PENDING">Pending review</option>
            <option value="APPROVED">Approved</option>
            <option value="REJECTED">Rejected</option>
          </Select>
        ) : (
          <span className="text-xs text-slate-500">Showing submissions waiting for a decision</span>
        )}
      </div>

      {listQuery.isError ? <Alert variant="danger" title="Unable to load KYC submissions" className="mb-4">{errorMessage(listQuery.error)}</Alert> : null}

      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <table className="table-base">
            <thead>
              <tr>
                <Th>Applicant</Th>
                <Th>ID document</Th>
                <Th className="text-right">Documents</Th>
                <Th>Submitted</Th>
                <Th>Status</Th>
                <Th>Reviewed</Th>
                <Th className="text-right">Actions</Th>
              </tr>
            </thead>
            <tbody>
              {listQuery.isLoading ? (
                <TableStateRow colSpan={7}>Loading KYC submissions…</TableStateRow>
              ) : !list || list.content.length === 0 ? (
                <tr>
                  <td colSpan={7}>
                    <EmptyState
                      icon={ShieldCheck}
                      title={tab === 'pending' ? 'No pending KYC submissions' : 'No KYC submissions found'}
                      description={
                        tab === 'pending'
                          ? 'Every submitted KYC record has been reviewed. New submissions will appear here automatically.'
                          : 'Try a different status filter to see past decisions.'
                      }
                    />
                  </td>
                </tr>
              ) : (
                list.content.map((item) => (
                  <tr key={item.id} className="transition hover:bg-slate-50/70">
                    <Td>
                      <div className="flex items-center gap-3">
                        <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-slate-100 text-xs font-bold text-slate-600">
                          {initials(item.userName ?? item.fullName)}
                        </div>
                        <div className="min-w-0">
                          <div className="font-semibold text-slate-900">{item.userName ?? item.fullName}</div>
                          <div className="text-xs text-slate-500">{item.userEmail}</div>
                          <div className="text-[11px] text-slate-400">KYC #{item.id} · User #{item.userId}</div>
                        </div>
                      </div>
                    </Td>
                    <Td>
                      <div className="text-sm font-medium text-slate-800">{item.idDocumentType ? KYC_ID_TYPES.find((t) => t.value === item.idDocumentType)?.label ?? titleCase(item.idDocumentType) : '—'}</div>
                      <div className="font-mono text-xs text-slate-500">{item.idDocumentNumber ?? '—'}</div>
                    </Td>
                    <Td className="text-right font-semibold tabular-nums">{item.documentCount}</Td>
                    <Td className="whitespace-nowrap text-xs text-slate-600">{item.submittedAt ? formatDateTime(item.submittedAt) : '—'}</Td>
                    <Td><StatusBadge status={item.status} /></Td>
                    <Td className="whitespace-nowrap text-xs text-slate-600">
                      {item.reviewedAt ? (
                        <>
                          <div>{formatDateTime(item.reviewedAt)}</div>
                          <div className="text-slate-400">{item.reviewedByName ?? '—'}</div>
                        </>
                      ) : (
                        '—'
                      )}
                    </Td>
                    <Td className="text-right">
                      <Button size="sm" variant={item.status === 'PENDING' ? 'primary' : 'outline'} icon={Eye} onClick={() => { setActionError(null); setRejectOpen(false); setSelectedId(item.id ?? null); }}>
                        {item.status === 'PENDING' ? 'Review' : 'View'}
                      </Button>
                    </Td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
        {list ? <Pagination page={list.page} totalPages={list.totalPages} totalElements={list.totalElements} onChange={setPage} /> : null}
      </Card>

      <Modal
        open={selectedId !== null}
        onClose={() => (busy ? undefined : closeReview())}
        size="xl"
        title={
          <span className="flex flex-wrap items-center gap-2">
            KYC submission {detail?.id ? `#${detail.id}` : ''}
            {detail ? <StatusBadge status={detail.status} /> : null}
          </span>
        }
        description={detail ? `${detail.userName ?? detail.fullName} · ${detail.userEmail} · User #${detail.userId}` : undefined}
      >
        {detailQuery.isLoading ? (
          <div className="flex items-center justify-center gap-2 py-16 text-sm text-slate-500"><Spinner /> Loading submission…</div>
        ) : detailQuery.isError || !detail ? (
          <Alert variant="danger" title="Unable to load this KYC submission">{errorMessage(detailQuery.error)}</Alert>
        ) : (
          <div className="space-y-5">
            {actionError ? <Alert variant="danger">{actionError}</Alert> : null}
            {detail.status === 'REJECTED' && detail.rejectionReason ? (
              <Alert variant="danger" title={`Rejected ${detail.reviewedAt ? `on ${formatDateTime(detail.reviewedAt)}` : ''}`}>
                {detail.rejectionReason}
              </Alert>
            ) : null}

            <div className="grid gap-6 lg:grid-cols-2">
              <div>
                <h3 className="mb-3 text-sm font-semibold text-slate-900">Applicant details</h3>
                <dl className="grid grid-cols-2 gap-x-4 gap-y-4 rounded-xl border border-slate-200 bg-slate-50/60 p-4">
                  <DetailItem label="Full name" className="col-span-2">{detail.fullName ?? '—'}</DetailItem>
                  <DetailItem label="Date of birth">{formatDate(detail.dateOfBirth)}</DetailItem>
                  <DetailItem label="Phone">{detail.phone ?? '—'}</DetailItem>
                  <DetailItem label="ID document type">{detail.idDocumentType ? KYC_ID_TYPES.find((t) => t.value === detail.idDocumentType)?.label ?? titleCase(detail.idDocumentType) : '—'}</DetailItem>
                  <DetailItem label="ID document number"><span className="font-mono">{detail.idDocumentNumber ?? '—'}</span></DetailItem>
                  <DetailItem label="Address" className="col-span-2">{detail.address ?? '—'}</DetailItem>
                  <DetailItem label="Submitted at">{formatDateTime(detail.submittedAt)}</DetailItem>
                  <DetailItem label="Account KYC status"><StatusBadge status={detail.status} /></DetailItem>
                </dl>
              </div>

              <div>
                <h3 className="mb-3 text-sm font-semibold text-slate-900">Supporting documents ({detail.documents.length})</h3>
                {detail.documents.length === 0 ? (
                  <div className="rounded-xl border border-dashed border-slate-300 p-6 text-center text-sm text-slate-500">
                    <FileText className="mx-auto mb-2 h-6 w-6 text-slate-300" aria-hidden />
                    No supporting documents were uploaded.
                  </div>
                ) : (
                  <ul className="space-y-2">
                    {detail.documents.map((doc) => (
                      <li key={doc.id} className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-slate-200 px-3.5 py-2.5">
                        <div className="flex min-w-0 items-center gap-2.5">
                          <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg bg-slate-100 text-slate-500">
                            <IdCard className="h-4 w-4" aria-hidden />
                          </div>
                          <div className="min-w-0">
                            <div className="truncate text-sm font-medium text-slate-800">{doc.originalFileName}</div>
                            <div className="text-[11px] text-slate-500">{titleCase(doc.documentType ?? 'Document')} · {formatFileSize(doc.fileSize)}</div>
                          </div>
                        </div>
                        <div className="flex gap-1.5">
                          <Button size="sm" variant="outline" icon={Eye} onClick={() => setPreviewDoc(doc)}>View</Button>
                          <Button
                            size="sm"
                            variant="ghost"
                            icon={Download}
                            onClick={() => downloadFile(`/kyc/documents/${doc.id}`, {}, doc.originalFileName).catch((err) => toast.error('Download failed', errorMessage(err)))}
                          >
                            Download
                          </Button>
                        </div>
                      </li>
                    ))}
                  </ul>
                )}

                <h3 className="mb-3 mt-5 text-sm font-semibold text-slate-900">Review history</h3>
                {detail.history.length === 0 ? (
                  <p className="text-sm text-slate-500">No review actions recorded yet.</p>
                ) : (
                  <ol className="space-y-3">
                    {[...detail.history].reverse().map((entry) => (
                      <li key={entry.id} className="flex items-start gap-2.5 text-sm">
                        <span className="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-brand-500" aria-hidden />
                        <div className="min-w-0">
                          <div className="font-medium text-slate-800">
                            {titleCase(entry.action)} <span className="font-normal text-slate-500">by {entry.actorName ?? `User #${entry.actorUserId}`}</span>
                          </div>
                          <div className="text-xs text-slate-500">{formatDateTime(entry.createdAt)}</div>
                          {entry.reason ? <div className="mt-1 rounded-lg bg-slate-50 px-2.5 py-1.5 text-xs text-slate-700">{entry.reason}</div> : null}
                        </div>
                      </li>
                    ))}
                  </ol>
                )}
              </div>
            </div>

            {detail.status === 'PENDING' ? (
              <div className="rounded-2xl border border-slate-200 bg-slate-50/70 p-5">
                {!rejectOpen ? (
                  <div className="flex flex-wrap items-center justify-between gap-3">
                    <div>
                      <div className="text-sm font-semibold text-slate-900">Make a decision</div>
                      <div className="text-xs text-slate-500">Approving verifies the account holder. Rejecting requires a clear reason so they can correct the submission.</div>
                    </div>
                    <div className="flex flex-wrap gap-2">
                      <Button icon={BadgeCheck} loading={approveMutation.isPending} disabled={busy} onClick={() => { setActionError(null); approveMutation.mutate(detail.id as number); }}>
                        Approve KYC
                      </Button>
                      <Button variant="danger" icon={ShieldX} disabled={busy} onClick={() => { setActionError(null); setRejectOpen(true); }}>
                        Reject…
                      </Button>
                    </div>
                  </div>
                ) : (
                  <div className="space-y-3">
                    <div className="flex items-center gap-2 text-sm font-semibold text-rose-800">
                      <XCircle className="h-4 w-4" aria-hidden /> Reject this KYC submission
                    </div>
                    <Field label="Rejection reason" htmlFor="kyc-reject-reason" required hint="Shared with the account holder and stored permanently in the review history.">
                      <Textarea
                        id="kyc-reject-reason"
                        rows={3}
                        maxLength={500}
                        value={rejectReason}
                        onChange={(event) => setRejectReason(event.target.value)}
                        placeholder="e.g. The uploaded address proof is unreadable. Please upload a clear copy."
                        invalid={Boolean(actionError)}
                      />
                    </Field>
                    <div className="flex flex-wrap justify-end gap-2">
                      <Button variant="outline" disabled={rejectMutation.isPending} onClick={() => { setRejectOpen(false); setRejectReason(''); setActionError(null); }}>Back</Button>
                      <Button
                        variant="danger"
                        icon={ShieldX}
                        loading={rejectMutation.isPending}
                        disabled={rejectReason.trim().length === 0}
                        onClick={() => {
                          if (rejectReason.trim().length === 0) {
                            setActionError('A rejection reason is required.');
                            return;
                          }
                          setActionError(null);
                          rejectMutation.mutate({ id: detail.id as number, reason: rejectReason.trim() });
                        }}
                      >
                        Confirm rejection
                      </Button>
                    </div>
                  </div>
                )}
              </div>
            ) : detail.status === 'APPROVED' ? (
              <div className="flex items-center gap-2.5 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-800">
                <CheckCircle2 className="h-4 w-4 shrink-0" aria-hidden />
                Approved {detail.reviewedAt ? `on ${formatDateTime(detail.reviewedAt)}` : ''}{detail.reviewedByName ? ` by ${detail.reviewedByName}` : ''}. Approved KYC records are locked.
              </div>
            ) : detail.status === 'REJECTED' ? (
              <div className="flex items-center gap-2.5 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-900">
                <CalendarClock className="h-4 w-4 shrink-0" aria-hidden />
                The account holder can correct their details and resubmit. A new submission will appear in the pending queue.
              </div>
            ) : null}
          </div>
        )}
      </Modal>

      <DocumentPreviewModal doc={previewDoc} onClose={() => setPreviewDoc(null)} />
    </div>
  );
}
