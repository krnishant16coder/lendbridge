import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Ban, Check, Copy, Link2, MailPlus, Search, Send } from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams, formatDateTime } from '@/lib/format';
import { errorMessage } from '@/lib/errors';
import { EMAIL_REGEX, INVITATION_STATUS_OPTIONS, ROLE_LABEL, ROLE_OPTIONS } from '@/lib/constants';
import { useDebouncedValue } from '@/hooks/useDebouncedValue';
import {
  Alert,
  Badge,
  Button,
  Card,
  ConfirmDialog,
  EmptyState,
  Field,
  Input,
  Modal,
  PageHeader,
  Pagination,
  Select,
  StatusBadge,
  TableStateRow,
  Td,
  Th,
} from '@/components/ui';
import { useToast } from '@/components/toast';
import type { CreateInvitationRequest, InvitationResponse, InvitationStatus, PageResponse } from '@/types/api';

const schema = z.object({
  name: z.string().trim().min(1, 'Name is required').max(150, 'Name must be at most 150 characters'),
  email: z.string().trim().min(1, 'Email is required').regex(EMAIL_REGEX, 'Enter a valid email address'),
  role: z.enum(['ADMIN', 'FUNDS_PROVIDER', 'FUNDS_RECIPIENT']),
});

type FormValues = z.infer<typeof schema>;

export function AdminInvitationsPage() {
  const toast = useToast();
  const queryClient = useQueryClient();
  const [status, setStatus] = useState<'' | InvitationStatus>('');
  const [q, setQ] = useState('');
  const [page, setPage] = useState(0);
  const [createOpen, setCreateOpen] = useState(false);
  const [createdInvite, setCreatedInvite] = useState<InvitationResponse | null>(null);
  const [copiedId, setCopiedId] = useState<number | null>(null);
  const [revokeTarget, setRevokeTarget] = useState<InvitationResponse | null>(null);
  const [serverError, setServerError] = useState<string | null>(null);
  const debouncedQ = useDebouncedValue(q.trim(), 350);

  const query = useQuery({
    queryKey: ['admin-invitations', { status, q: debouncedQ, page }],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<InvitationResponse>>('/admin/invitations', {
        params: cleanParams({ status, q: debouncedQ, page, size: 15, sort: 'createdAt,desc' }),
      });
      return data;
    },
  });

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({
    resolver: zodResolver(schema),
    defaultValues: { name: '', email: '', role: 'FUNDS_PROVIDER' },
  });

  const createMutation = useMutation({
    mutationFn: async (values: FormValues) => {
      const payload: CreateInvitationRequest = { name: values.name.trim(), email: values.email.trim(), role: values.role };
      const { data } = await api.post<InvitationResponse>('/admin/invitations', payload);
      return data;
    },
    onSuccess: (created) => {
      setCreateOpen(false);
      reset();
      setCreatedInvite(created);
      queryClient.invalidateQueries({ queryKey: ['admin-invitations'] });
      toast.success('Invitation created', `An invitation was created for ${created.email}.`);
    },
    onError: (error) => setServerError(errorMessage(error, 'Unable to create the invitation.')),
  });

  const revokeMutation = useMutation({
    mutationFn: async (invitation: InvitationResponse) => (await api.patch<InvitationResponse>(`/admin/invitations/${invitation.id}/revoke`)).data,
    onSuccess: (updated) => {
      toast.success('Invitation revoked', `The invitation for ${updated.email} can no longer be used.`);
      setRevokeTarget(null);
      queryClient.invalidateQueries({ queryKey: ['admin-invitations'] });
    },
    onError: (error) => toast.error('Unable to revoke invitation', errorMessage(error)),
  });

  const copyLink = async (invite: InvitationResponse) => {
    if (!invite.inviteUrl) return;
    try {
      await navigator.clipboard.writeText(invite.inviteUrl);
      setCopiedId(invite.id);
      window.setTimeout(() => setCopiedId((current) => (current === invite.id ? null : current)), 2000);
      toast.success('Link copied', 'The invitation link is on your clipboard.');
    } catch {
      toast.error('Copy failed', 'Select the link and copy it manually.');
    }
  };

  const openCreate = () => {
    setServerError(null);
    reset({ name: '', email: '', role: 'FUNDS_PROVIDER' });
    setCreateOpen(true);
  };

  const onSubmit = (values: FormValues) => {
    setServerError(null);
    createMutation.mutate(values);
  };

  const data = query.data;

  return (
    <div>
      <PageHeader
        title="Invitations"
        description="LendBridge is invitation-only. Invite administrators, funds providers and funds recipients by email."
        actions={<Button icon={MailPlus} onClick={openCreate}>New invitation</Button>}
      />

      <Alert variant="info" className="mb-5">
        Invitations are time-limited and single-use. When email delivery is disabled in this environment, the API returns the invitation link so you can share it securely.
      </Alert>

      {createdInvite ? (
        <Card className="mb-5 border-emerald-200 bg-emerald-50/70">
          <div className="flex flex-wrap items-start justify-between gap-4 p-5">
            <div className="min-w-0 flex-1">
              <div className="flex items-center gap-2 text-sm font-semibold text-emerald-900">
                <Link2 className="h-4 w-4" aria-hidden /> Invitation ready for {createdInvite.name} ({createdInvite.email})
              </div>
              {createdInvite.inviteUrl ? (
                <>
                  <p className="mt-1 text-xs text-emerald-800">
                    Share this single-use link securely. It expires on {formatDateTime(createdInvite.expiresAt)}.
                  </p>
                  <div className="mt-3 flex flex-wrap items-center gap-2">
                    <code className="max-w-full flex-1 overflow-x-auto whitespace-nowrap rounded-lg border border-emerald-200 bg-white px-3 py-2 text-xs text-slate-700">
                      {createdInvite.inviteUrl}
                    </code>
                    <Button variant="outline" size="sm" icon={Copy} onClick={() => copyLink(createdInvite)}>
                      Copy link
                    </Button>
                  </div>
                </>
              ) : (
                <p className="mt-1 text-xs text-emerald-800">
                  An invitation email is being delivered to {createdInvite.email}. It expires on {formatDateTime(createdInvite.expiresAt)}.
                </p>
              )}
            </div>
            <Button variant="ghost" size="sm" onClick={() => setCreatedInvite(null)}>Dismiss</Button>
          </div>
        </Card>
      ) : null}

      <Card className="mb-5 p-4">
        <div className="grid gap-3 md:grid-cols-[minmax(0,1fr)_200px_auto]">
          <div className="relative">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden />
            <Input
              value={q}
              onChange={(event) => {
                setQ(event.target.value);
                setPage(0);
              }}
              placeholder="Search by name or email…"
              className="pl-9"
              aria-label="Search invitations"
            />
          </div>
          <Select
            value={status}
            onChange={(event) => {
              setStatus(event.target.value as '' | InvitationStatus);
              setPage(0);
            }}
            aria-label="Filter by status"
          >
            <option value="">All statuses</option>
            {INVITATION_STATUS_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
          <Button
            variant="ghost"
            onClick={() => {
              setQ('');
              setStatus('');
              setPage(0);
            }}
            disabled={!q && !status}
          >
            Clear filters
          </Button>
        </div>
      </Card>

      {query.isError ? <Alert variant="danger" title="Unable to load invitations" className="mb-4">{errorMessage(query.error)}</Alert> : null}

      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <table className="table-base">
            <thead>
              <tr>
                <Th>Invitee</Th>
                <Th>Role</Th>
                <Th>Status</Th>
                <Th>Invited by</Th>
                <Th>Created</Th>
                <Th>Expires</Th>
                <Th>Accepted / revoked</Th>
                <Th className="text-right">Actions</Th>
              </tr>
            </thead>
            <tbody>
              {query.isLoading ? (
                <TableStateRow colSpan={8}>Loading invitations…</TableStateRow>
              ) : !data || data.content.length === 0 ? (
                <tr>
                  <td colSpan={8}>
                    <EmptyState
                      icon={MailPlus}
                      title="No invitations found"
                      description="Create an invitation to onboard a new administrator, funds provider or funds recipient."
                      action={<Button size="sm" icon={MailPlus} onClick={openCreate}>New invitation</Button>}
                    />
                  </td>
                </tr>
              ) : (
                data.content.map((invite) => (
                  <tr key={invite.id} className="transition hover:bg-slate-50/70">
                    <Td>
                      <div className="font-semibold text-slate-900">{invite.name}</div>
                      <div className="text-xs text-slate-500">{invite.email}</div>
                    </Td>
                    <Td>
                      <Badge tone={invite.role === 'ADMIN' ? 'purple' : invite.role === 'FUNDS_PROVIDER' ? 'info' : 'success'}>
                        {ROLE_LABEL[invite.role]}
                      </Badge>
                    </Td>
                    <Td><StatusBadge status={invite.status} /></Td>
                    <Td className="text-xs text-slate-600">{invite.invitedByName ?? '—'}</Td>
                    <Td className="whitespace-nowrap text-xs text-slate-600">{formatDateTime(invite.createdAt)}</Td>
                    <Td className="whitespace-nowrap text-xs text-slate-600">{formatDateTime(invite.expiresAt)}</Td>
                    <Td className="whitespace-nowrap text-xs text-slate-600">
                      {invite.acceptedAt ? formatDateTime(invite.acceptedAt) : invite.revokedAt ? formatDateTime(invite.revokedAt) : '—'}
                    </Td>
                    <Td className="text-right">
                      <div className="flex justify-end gap-1.5">
                        {invite.status === 'PENDING' && invite.inviteUrl ? (
                          <Button size="sm" variant="outline" icon={copiedId === invite.id ? Check : Copy} onClick={() => copyLink(invite)}>
                            {copiedId === invite.id ? 'Copied' : 'Copy link'}
                          </Button>
                        ) : null}
                        {invite.status === 'PENDING' ? (
                          <Button size="sm" variant="danger-soft" icon={Ban} onClick={() => setRevokeTarget(invite)}>
                            Revoke
                          </Button>
                        ) : null}
                      </div>
                    </Td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
        {data ? <Pagination page={data.page} totalPages={data.totalPages} totalElements={data.totalElements} onChange={setPage} /> : null}
      </Card>

      <Modal
        open={createOpen}
        onClose={() => (createMutation.isPending ? undefined : setCreateOpen(false))}
        title="Invite a new user"
        description="The invitee will set their own password after opening the single-use invitation link."
        footer={
          <>
            <Button variant="outline" onClick={() => setCreateOpen(false)} disabled={createMutation.isPending}>Cancel</Button>
            <Button
              icon={Send}
              loading={createMutation.isPending || isSubmitting}
              onClick={handleSubmit(onSubmit)}
            >
              Create invitation
            </Button>
          </>
        }
      >
        <form onSubmit={handleSubmit(onSubmit)} className="space-y-4" noValidate>
          {serverError ? <Alert variant="danger">{serverError}</Alert> : null}
          <Field label="Full name" htmlFor="invite-name" error={errors.name?.message} required>
            <Input id="invite-name" placeholder="e.g. Priya Sharma" invalid={Boolean(errors.name)} {...register('name')} />
          </Field>
          <Field label="Email address" htmlFor="invite-email" error={errors.email?.message} required>
            <Input id="invite-email" type="email" placeholder="name@organisation.com" invalid={Boolean(errors.email)} {...register('email')} />
          </Field>
          <Field
            label="Role"
            htmlFor="invite-role"
            error={errors.role?.message}
            hint={
              <>
                <strong>Funds Provider</strong> — provider ledger only. <strong>Funds Recipient</strong> — recipient ledger only. The two ledgers are fully independent.
              </>
            }
            required
          >
            <Select id="invite-role" invalid={Boolean(errors.role)} {...register('role')}>
              {ROLE_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </Select>
          </Field>
        </form>
      </Modal>

      <ConfirmDialog
        open={Boolean(revokeTarget)}
        title="Revoke invitation"
        tone="danger"
        confirmLabel="Revoke invitation"
        loading={revokeMutation.isPending}
        onClose={() => setRevokeTarget(null)}
        onConfirm={() => {
          if (revokeTarget) revokeMutation.mutate(revokeTarget);
        }}
        message={
          revokeTarget ? (
            <>
              The invitation for <span className="font-semibold text-slate-800">{revokeTarget.name}</span> ({revokeTarget.email}) will stop working immediately. You can create a new invitation afterwards.
            </>
          ) : null
        }
      />
    </div>
  );
}
