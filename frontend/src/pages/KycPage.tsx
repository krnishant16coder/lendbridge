import { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import {
  BadgeCheck,
  CalendarClock,
  CheckCircle2,
  Clock,
  Download,
  Eye,
  FileText,
  IdCard,
  Paperclip,
  ShieldAlert,
  ShieldCheck,
  Trash2,
  UploadCloud,
} from 'lucide-react';
import { api } from '@/lib/api';
import { downloadFile } from '@/lib/download';
import { cn } from '@/lib/cn';
import { errorMessage, toApiError } from '@/lib/errors';
import { formatDate, formatDateTime, formatFileSize, titleCase } from '@/lib/format';
import { KYC_ID_TYPES, PHONE_REGEX } from '@/lib/constants';
import { useAuth } from '@/auth/AuthContext';
import { DocumentPreviewModal } from '@/components/DocumentPreview';
import {
  Alert,
  Button,
  Card,
  CardHeader,
  DetailItem,
  EmptyState,
  Field,
  Input,
  PageHeader,
  Select,
  Spinner,
  StatusBadge,
  Textarea,
} from '@/components/ui';
import { useToast } from '@/components/toast';
import type { KycDocumentResponse, KycResponse } from '@/types/api';

const ACCEPTED = ['application/pdf', 'image/png', 'image/jpeg'];
const MAX_FILE_SIZE = 5 * 1024 * 1024;
const MAX_DOCUMENTS = 5;

const schema = z.object({
  fullName: z.string().trim().min(1, 'Full name is required').max(150, 'Full name must be at most 150 characters'),
  dateOfBirth: z
    .string()
    .min(1, 'Date of birth is required')
    .refine((value) => !Number.isNaN(Date.parse(value)) && new Date(value) < new Date(), 'Date of birth must be in the past'),
  phone: z.string().trim().regex(PHONE_REGEX, 'Phone must contain 7-20 digits and may include +, -, spaces or parentheses'),
  address: z.string().trim().min(1, 'Address is required').max(500, 'Address must be at most 500 characters'),
  idDocumentType: z.enum(['AADHAAR', 'PAN', 'PASSPORT', 'DRIVING_LICENSE', 'VOTER_ID']),
  idDocumentNumber: z.string().trim().min(1, 'Identity document number is required').max(60, 'Must be at most 60 characters'),
});

type FormValues = z.infer<typeof schema>;

interface PickedFile {
  file: File;
  error?: string;
}

export function KycPage() {
  const { user, reloadUser } = useAuth();
  const toast = useToast();
  const queryClient = useQueryClient();
  const fileInputRef = useRef<HTMLInputElement>(null);
  const [files, setFiles] = useState<PickedFile[]>([]);
  const [fileError, setFileError] = useState<string | null>(null);
  const [serverError, setServerError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [dragActive, setDragActive] = useState(false);
  const [previewDoc, setPreviewDoc] = useState<KycDocumentResponse | null>(null);

  const kycQuery = useQuery({
    queryKey: ['kyc', 'me'],
    queryFn: async () => (await api.get<KycResponse>('/kyc/me')).data,
  });

  const kyc = kycQuery.data;
  const status = kyc?.status ?? 'NOT_SUBMITTED';
  const canSubmit = status === 'NOT_SUBMITTED' || status === 'REJECTED';

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<FormValues>({
    resolver: zodResolver(schema),
    defaultValues: {
      fullName: '',
      dateOfBirth: '',
      phone: '',
      address: '',
      idDocumentType: 'AADHAAR',
      idDocumentNumber: '',
    },
  });

  useEffect(() => {
    if (!kyc) return;
    reset({
      fullName: kyc.fullName ?? user?.fullName ?? '',
      dateOfBirth: kyc.dateOfBirth ?? '',
      phone: kyc.phone ?? user?.phone ?? '',
      address: kyc.address ?? '',
      idDocumentType: kyc.idDocumentType ?? 'AADHAAR',
      idDocumentNumber: kyc.idDocumentNumber ?? '',
    });
  }, [kyc, reset, user]);

  const existingDocumentCount = kyc?.documents?.length ?? 0;
  const remainingSlots = Math.max(MAX_DOCUMENTS - existingDocumentCount, 0);

  const addFiles = (incoming: FileList | File[]) => {
    setFileError(null);
    const next: PickedFile[] = [...files];
    for (const file of Array.from(incoming)) {
      let error: string | undefined;
      if (!ACCEPTED.includes(file.type)) error = 'Only PDF, PNG or JPEG files are accepted.';
      else if (file.size > MAX_FILE_SIZE) error = 'File exceeds the 5 MB size limit.';
      else if (file.size === 0) error = 'File is empty.';
      next.push({ file, error });
    }
    if (next.length > remainingSlots) {
      setFileError(`You can upload at most ${remainingSlots} more document${remainingSlots === 1 ? '' : 's'} (limit ${MAX_DOCUMENTS} per KYC record).`);
      return;
    }
    setFiles(next);
  };

  const submitMutation = useMutation({
    mutationFn: async (values: FormValues) => {
      const form = new FormData();
      form.append('fullName', values.fullName.trim());
      form.append('dateOfBirth', values.dateOfBirth);
      form.append('phone', values.phone.trim());
      form.append('address', values.address.trim());
      form.append('idDocumentType', values.idDocumentType);
      form.append('idDocumentNumber', values.idDocumentNumber.trim());
      files.forEach((picked) => form.append('documents', picked.file));
      const { data } = await api.post<KycResponse>('/kyc/me', form);
      return data;
    },
    onSuccess: (data) => {
      queryClient.setQueryData(['kyc', 'me'], data);
      queryClient.invalidateQueries({ queryKey: ['notifications'] });
      setFiles([]);
      setFieldErrors({});
      void reloadUser();
      toast.success('KYC submitted', 'Your details and documents were submitted for manual review.');
    },
    onError: (error) => {
      const apiError = toApiError(error);
      setServerError(apiError.message);
      const map: Record<string, string> = {};
      for (const item of apiError.fieldErrors) map[item.field] = item.message;
      setFieldErrors(map);
    },
  });

  const onSubmit = (values: FormValues) => {
    setServerError(null);
    setFieldErrors({});
    if (files.some((picked) => picked.error)) {
      setFileError('Remove the invalid files before submitting.');
      return;
    }
    if (existingDocumentCount + files.length === 0) {
      setFileError('At least one supporting document is required.');
      return;
    }
    submitMutation.mutate(values);
  };

  const history = useMemo(() => [...(kyc?.history ?? [])].reverse(), [kyc?.history]);

  if (kycQuery.isLoading) {
    return (
      <div className="mx-auto max-w-6xl">
        <PageHeader title="KYC verification" description="Complete your identity verification to comply with account requirements." />
        <Card><div className="flex items-center justify-center gap-2 py-16 text-sm text-slate-500"><Spinner /> Loading your KYC status…</div></Card>
      </div>
    );
  }

  if (kycQuery.isError) {
    return (
      <div className="mx-auto max-w-6xl">
        <PageHeader title="KYC verification" />
        <Alert variant="danger" title="Unable to load KYC status">{errorMessage(kycQuery.error)}</Alert>
      </div>
    );
  }

  const statusBanner = {
    NOT_SUBMITTED: {
      variant: 'info' as const,
      icon: IdCard,
      title: 'Identity verification not submitted',
      text: 'Submit your personal details and a supporting identity document. An administrator will review your submission manually.',
    },
    PENDING: {
      variant: 'warning' as const,
      icon: Clock,
      title: 'Your KYC is under review',
      text: 'Your submission is waiting for manual review by an administrator. You will be notified once a decision is made.',
    },
    APPROVED: {
      variant: 'success' as const,
      icon: BadgeCheck,
      title: 'Your KYC is approved',
      text: 'Your identity has been verified. Approved KYC records are locked and cannot be resubmitted.',
    },
    REJECTED: {
      variant: 'danger' as const,
      icon: ShieldAlert,
      title: 'Your KYC submission was rejected',
      text: 'Review the rejection reason below, correct your details or documents, and resubmit for another review.',
    },
  }[status];

  const BannerIcon = statusBanner.icon;

  return (
    <div className="mx-auto max-w-6xl space-y-6">
      <PageHeader
        title="KYC verification"
        description="Manual identity verification for Funds Providers and Funds Recipients. Documents are stored privately and are only accessible to you and administrators."
      />

      <div
        className={cn(
          'flex flex-col gap-4 rounded-2xl border p-5 sm:flex-row sm:items-start',
          statusBanner.variant === 'info' && 'border-sky-200 bg-sky-50',
          statusBanner.variant === 'warning' && 'border-amber-200 bg-amber-50',
          statusBanner.variant === 'success' && 'border-emerald-200 bg-emerald-50',
          statusBanner.variant === 'danger' && 'border-rose-200 bg-rose-50',
        )}
      >
        <div
          className={cn(
            'flex h-11 w-11 shrink-0 items-center justify-center rounded-xl',
            statusBanner.variant === 'info' && 'bg-sky-100 text-sky-600',
            statusBanner.variant === 'warning' && 'bg-amber-100 text-amber-600',
            statusBanner.variant === 'success' && 'bg-emerald-100 text-emerald-600',
            statusBanner.variant === 'danger' && 'bg-rose-100 text-rose-600',
          )}
        >
          <BannerIcon className="h-5 w-5" aria-hidden />
        </div>
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-base font-semibold text-slate-900">{statusBanner.title}</h2>
            <StatusBadge status={status} />
          </div>
          <p className="mt-1 text-sm leading-relaxed text-slate-600">{statusBanner.text}</p>
          {status === 'REJECTED' && kyc?.rejectionReason ? (
            <div className="mt-3 rounded-xl border border-rose-200 bg-white/70 px-4 py-3 text-sm text-rose-800">
              <span className="font-semibold">Rejection reason: </span>
              {kyc.rejectionReason}
              {kyc.reviewedAt ? <span className="ml-1 text-xs text-rose-600">({formatDateTime(kyc.reviewedAt)}{kyc.reviewedByName ? ` by ${kyc.reviewedByName}` : ''})</span> : null}
            </div>
          ) : null}
        </div>
      </div>

      {kyc && kyc.id && status !== 'NOT_SUBMITTED' ? (
        <div className="grid gap-6 lg:grid-cols-[minmax(0,1.25fr)_minmax(0,1fr)]">
          <Card>
            <CardHeader title="Submitted details" subtitle={`Last submitted ${formatDateTime(kyc.submittedAt)}`} />
            <dl className="grid grid-cols-2 gap-x-5 gap-y-4 p-5 sm:grid-cols-3">
              <DetailItem label="Full name">{kyc.fullName ?? '—'}</DetailItem>
              <DetailItem label="Date of birth">{formatDate(kyc.dateOfBirth)}</DetailItem>
              <DetailItem label="Phone">{kyc.phone ?? '—'}</DetailItem>
              <DetailItem label="ID document type">{kyc.idDocumentType ? KYC_ID_TYPES.find((t) => t.value === kyc.idDocumentType)?.label ?? titleCase(kyc.idDocumentType) : '—'}</DetailItem>
              <DetailItem label="ID document number"><span className="font-mono">{kyc.idDocumentNumber ?? '—'}</span></DetailItem>
              <DetailItem label="Reviewed by">{kyc.reviewedByName ?? '—'}</DetailItem>
              <DetailItem label="Address" className="col-span-2 sm:col-span-3">{kyc.address ?? '—'}</DetailItem>
            </dl>
            <div className="border-t border-slate-100 p-5">
              <h3 className="mb-3 flex items-center gap-1.5 text-sm font-semibold text-slate-900">
                <Paperclip className="h-4 w-4 text-slate-400" aria-hidden /> Supporting documents ({kyc.documents.length})
              </h3>
              {kyc.documents.length === 0 ? (
                <p className="text-sm text-slate-500">No documents on file.</p>
              ) : (
                <ul className="divide-y divide-slate-100 overflow-hidden rounded-xl border border-slate-200">
                  {kyc.documents.map((doc) => (
                    <li key={doc.id} className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
                      <div className="flex min-w-0 items-center gap-3">
                        <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg bg-slate-100 text-slate-500">
                          <FileText className="h-4 w-4" aria-hidden />
                        </div>
                        <div className="min-w-0">
                          <div className="truncate text-sm font-medium text-slate-800">{doc.originalFileName}</div>
                          <div className="text-xs text-slate-500">
                            {titleCase(doc.documentType ?? 'Document')} · {formatFileSize(doc.fileSize)} · {formatDateTime(doc.uploadedAt)}
                          </div>
                        </div>
                      </div>
                      <div className="flex items-center gap-1.5">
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
            </div>
          </Card>

          <Card>
            <CardHeader title="Review history" subtitle="Every submission and decision is recorded." />
            <div className="p-5">
              {history.length === 0 ? (
                <EmptyState icon={CalendarClock} title="No review activity yet" description="Your submission has been received and is awaiting review." />
              ) : (
                <ol className="relative space-y-5 border-l border-slate-200 pl-5">
                  {history.map((entry) => (
                    <li key={entry.id} className="relative">
                      <span className="absolute -left-[27px] top-1 flex h-3.5 w-3.5 items-center justify-center rounded-full border-2 border-white bg-brand-500 ring-2 ring-brand-100" aria-hidden />
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="text-sm font-semibold text-slate-900">{titleCase(entry.action)}</span>
                        <span className="text-xs text-slate-500">{formatDateTime(entry.createdAt)}</span>
                      </div>
                      <div className="text-xs text-slate-500">by {entry.actorName ?? `User #${entry.actorUserId}`}</div>
                      {entry.reason ? <div className="mt-1.5 rounded-lg bg-slate-50 px-3 py-2 text-xs text-slate-700">{entry.reason}</div> : null}
                    </li>
                  ))}
                </ol>
              )}
            </div>
          </Card>
        </div>
      ) : null}

      {canSubmit ? (
        <Card>
          <CardHeader
            title={status === 'REJECTED' ? 'Resubmit KYC' : 'Submit KYC details'}
            subtitle="All fields are required. You can upload up to 5 documents (PDF, PNG or JPEG, max 5 MB each)."
          />
          <form onSubmit={handleSubmit(onSubmit)} className="space-y-6 p-5" noValidate>
            {serverError ? <Alert variant="danger" title="Submission failed">{serverError}</Alert> : null}
            <div className="grid gap-5 sm:grid-cols-2">
              <Field label="Full name (as on ID document)" htmlFor="kyc-fullName" error={errors.fullName?.message ?? fieldErrors.fullName} required>
                <Input id="kyc-fullName" autoComplete="name" invalid={Boolean(errors.fullName || fieldErrors.fullName)} {...register('fullName')} />
              </Field>
              <Field label="Date of birth" htmlFor="kyc-dob" error={errors.dateOfBirth?.message ?? fieldErrors.dateOfBirth} required>
                <Input id="kyc-dob" type="date" max="2010-12-31" invalid={Boolean(errors.dateOfBirth || fieldErrors.dateOfBirth)} {...register('dateOfBirth')} />
              </Field>
              <Field label="Phone number" htmlFor="kyc-phone" error={errors.phone?.message ?? fieldErrors.phone} required>
                <Input id="kyc-phone" autoComplete="tel" placeholder="+91 98765 43210" invalid={Boolean(errors.phone || fieldErrors.phone)} {...register('phone')} />
              </Field>
              <Field label="Identity document type" htmlFor="kyc-idType" error={errors.idDocumentType?.message ?? fieldErrors.idDocumentType} required>
                <Select id="kyc-idType" invalid={Boolean(errors.idDocumentType || fieldErrors.idDocumentType)} {...register('idDocumentType')}>
                  {KYC_ID_TYPES.map((type) => (
                    <option key={type.value} value={type.value}>{type.label}</option>
                  ))}
                </Select>
              </Field>
              <Field label="Identity document number" htmlFor="kyc-idNumber" error={errors.idDocumentNumber?.message ?? fieldErrors.idDocumentNumber} required>
                <Input id="kyc-idNumber" className="font-mono" invalid={Boolean(errors.idDocumentNumber || fieldErrors.idDocumentNumber)} {...register('idDocumentNumber')} />
              </Field>
              <Field label="Residential address" htmlFor="kyc-address" error={errors.address?.message ?? fieldErrors.address} className="sm:col-span-2" required>
                <Textarea id="kyc-address" rows={3} invalid={Boolean(errors.address || fieldErrors.address)} {...register('address')} />
              </Field>
            </div>

            <div>
              <div className="label-base">
                Supporting documents <span className="ml-0.5 text-rose-500">*</span>
              </div>
              {remainingSlots === 0 ? (
                <Alert variant="warning">You have reached the maximum of {MAX_DOCUMENTS} documents for this KYC record.</Alert>
              ) : (
                <>
                  <div
                    className={cn(
                      'relative flex flex-col items-center justify-center rounded-2xl border-2 border-dashed px-6 py-8 text-center transition',
                      dragActive ? 'border-brand-500 bg-brand-50' : 'border-slate-300 bg-slate-50/70 hover:border-brand-400 hover:bg-brand-50/40',
                    )}
                    onDragOver={(event) => {
                      event.preventDefault();
                      setDragActive(true);
                    }}
                    onDragLeave={() => setDragActive(false)}
                    onDrop={(event) => {
                      event.preventDefault();
                      setDragActive(false);
                      if (event.dataTransfer.files?.length) addFiles(event.dataTransfer.files);
                    }}
                  >
                    <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-white text-brand-600 shadow-card">
                      <UploadCloud className="h-5 w-5" aria-hidden />
                    </div>
                    <div className="mt-3 text-sm font-medium text-slate-800">Drag and drop files here, or</div>
                    <Button type="button" variant="outline" size="sm" className="mt-2" onClick={() => fileInputRef.current?.click()}>
                      Browse files
                    </Button>
                    <div className="mt-2 text-xs text-slate-500">
                      PDF, PNG or JPEG · up to 5 MB each · {remainingSlots} slot{remainingSlots === 1 ? '' : 's'} remaining
                    </div>
                    <input
                      ref={fileInputRef}
                      type="file"
                      multiple
                      accept=".pdf,.png,.jpg,.jpeg,application/pdf,image/png,image/jpeg"
                      className="sr-only"
                      onChange={(event) => {
                        if (event.target.files?.length) addFiles(event.target.files);
                        event.target.value = '';
                      }}
                    />
                  </div>
                  {fileError || fieldErrors.documents ? (
                    <p className="mt-2 text-xs font-medium text-rose-600" role="alert">{fileError ?? fieldErrors.documents}</p>
                  ) : null}
                  {files.length > 0 ? (
                    <ul className="mt-3 space-y-2">
                      {files.map((picked, index) => (
                        <li
                          key={`${picked.file.name}-${index}`}
                          className={cn(
                            'flex items-center justify-between gap-3 rounded-xl border px-3.5 py-2.5 text-sm',
                            picked.error ? 'border-rose-200 bg-rose-50' : 'border-slate-200 bg-white',
                          )}
                        >
                          <div className="flex min-w-0 items-center gap-2.5">
                            <FileText className="h-4 w-4 shrink-0 text-slate-400" aria-hidden />
                            <div className="min-w-0">
                              <div className="truncate font-medium text-slate-800">{picked.file.name}</div>
                              <div className={cn('text-xs', picked.error ? 'text-rose-600' : 'text-slate-500')}>
                                {formatFileSize(picked.file.size)}{picked.error ? ` · ${picked.error}` : ''}
                              </div>
                            </div>
                          </div>
                          <button
                            type="button"
                            aria-label={`Remove ${picked.file.name}`}
                            className="rounded-lg p-1.5 text-slate-400 transition hover:bg-rose-50 hover:text-rose-600"
                            onClick={() => setFiles((current) => current.filter((_, i) => i !== index))}
                          >
                            <Trash2 className="h-4 w-4" />
                          </button>
                        </li>
                      ))}
                    </ul>
                  ) : null}
                </>
              )}
              {existingDocumentCount > 0 ? (
                <p className="mt-2 text-xs text-slate-500">
                  You already have {existingDocumentCount} document{existingDocumentCount === 1 ? '' : 's'} on file. Newly uploaded files are added to your existing documents.
                </p>
              ) : null}
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-100 pt-5">
              <div className="flex items-center gap-1.5 text-xs text-slate-500">
                <ShieldCheck className="h-4 w-4 text-slate-400" aria-hidden /> Your documents are stored privately and never shared with other account holders.
              </div>
              <Button type="submit" size="lg" loading={submitMutation.isPending} icon={CheckCircle2}>
                {status === 'REJECTED' ? 'Resubmit for review' : 'Submit for review'}
              </Button>
            </div>
          </form>
        </Card>
      ) : null}

      <DocumentPreviewModal doc={previewDoc} onClose={() => setPreviewDoc(null)} />
    </div>
  );
}
