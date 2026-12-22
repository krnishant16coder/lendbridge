import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Search, UserCheck, UserRoundX, Users } from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams, formatDateTime, initials } from '@/lib/format';
import { errorMessage } from '@/lib/errors';
import { ROLE_LABEL, ROLE_OPTIONS, USER_STATUS_OPTIONS } from '@/lib/constants';
import { useAuth } from '@/auth/AuthContext';
import { useDebouncedValue } from '@/hooks/useDebouncedValue';
import {
  Alert,
  Badge,
  Button,
  Card,
  ConfirmDialog,
  EmptyState,
  Input,
  PageHeader,
  Pagination,
  Select,
  StatusBadge,
  TableStateRow,
  Td,
  Th,
} from '@/components/ui';
import { useToast } from '@/components/toast';
import type { PageResponse, Role, UserResponse, UserStatus } from '@/types/api';

function RoleBadge({ role }: { role: Role }) {
  return (
    <Badge tone={role === 'ADMIN' ? 'purple' : role === 'FUNDS_PROVIDER' ? 'info' : 'success'} dot>
      {ROLE_LABEL[role]}
    </Badge>
  );
}

export function AdminUsersPage() {
  const { user: currentUser } = useAuth();
  const toast = useToast();
  const queryClient = useQueryClient();
  const [q, setQ] = useState('');
  const [role, setRole] = useState<'' | Role>('');
  const [status, setStatus] = useState<'' | UserStatus>('');
  const [page, setPage] = useState(0);
  const [target, setTarget] = useState<{ user: UserResponse; action: 'activate' | 'deactivate' } | null>(null);
  const debouncedQ = useDebouncedValue(q.trim(), 350);

  const query = useQuery({
    queryKey: ['admin-users', { q: debouncedQ, role, status, page }],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<UserResponse>>('/admin/users', {
        params: cleanParams({ q: debouncedQ, role, status, page, size: 15, sort: 'createdAt,desc' }),
      });
      return data;
    },
  });

  const mutation = useMutation({
    mutationFn: async (payload: { user: UserResponse; action: 'activate' | 'deactivate' }) => {
      const { data } = await api.patch<UserResponse>(`/admin/users/${payload.user.id}/${payload.action}`);
      return data;
    },
    onSuccess: (updated, variables) => {
      toast.success(
        variables.action === 'activate' ? 'User activated' : 'User deactivated',
        `${updated.fullName} can ${variables.action === 'activate' ? 'now' : 'no longer'} sign in and use LendBridge.`,
      );
      setTarget(null);
      queryClient.invalidateQueries({ queryKey: ['admin-users'] });
    },
    onError: (error) => toast.error('Action failed', errorMessage(error)),
  });

  const resetPage = () => setPage(0);
  const data = query.data;

  return (
    <div>
      <PageHeader
        title="Users"
        description="All registered LendBridge accounts. New users join only through an administrator invitation."
        actions={
          <Link to="/admin/invitations">
            <Button icon={UserCheck}>Invite a user</Button>
          </Link>
        }
      />

      <Card className="mb-5 p-4">
        <div className="grid gap-3 md:grid-cols-[minmax(0,1fr)_200px_180px_auto]">
          <div className="relative">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden />
            <Input
              value={q}
              onChange={(event) => {
                setQ(event.target.value);
                resetPage();
              }}
              placeholder="Search by name or email…"
              className="pl-9"
              aria-label="Search users"
            />
          </div>
          <Select
            value={role}
            onChange={(event) => {
              setRole(event.target.value as '' | Role);
              resetPage();
            }}
            aria-label="Filter by role"
          >
            <option value="">All roles</option>
            {ROLE_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
          <Select
            value={status}
            onChange={(event) => {
              setStatus(event.target.value as '' | UserStatus);
              resetPage();
            }}
            aria-label="Filter by status"
          >
            <option value="">All statuses</option>
            {USER_STATUS_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
          <Button
            variant="ghost"
            onClick={() => {
              setQ('');
              setRole('');
              setStatus('');
              resetPage();
            }}
            disabled={!q && !role && !status}
          >
            Clear filters
          </Button>
        </div>
      </Card>

      {query.isError ? (
        <Alert variant="danger" title="Unable to load users" className="mb-4">{errorMessage(query.error)}</Alert>
      ) : null}

      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <table className="table-base">
            <thead>
              <tr>
                <Th>User</Th>
                <Th>Role</Th>
                <Th>Status</Th>
                <Th>KYC</Th>
                <Th>Last sign-in</Th>
                <Th>Joined</Th>
                <Th className="text-right">Actions</Th>
              </tr>
            </thead>
            <tbody>
              {query.isLoading ? (
                <TableStateRow colSpan={7}>Loading users…</TableStateRow>
              ) : !data || data.content.length === 0 ? (
                <tr>
                  <td colSpan={7}>
                    <EmptyState
                      icon={Users}
                      title="No users found"
                      description="Try adjusting the search or filters, or invite a new user to join LendBridge."
                      action={<Link to="/admin/invitations"><Button size="sm" variant="outline">Create invitation</Button></Link>}
                    />
                  </td>
                </tr>
              ) : (
                data.content.map((item) => {
                  const isSelf = currentUser?.id === item.id;
                  return (
                    <tr key={item.id} className="transition hover:bg-slate-50/70">
                      <Td>
                        <div className="flex items-center gap-3">
                          <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-brand-500 to-brand-700 text-xs font-bold text-white">
                            {initials(item.fullName)}
                          </div>
                          <div className="min-w-0">
                            <div className="flex items-center gap-1.5 font-semibold text-slate-900">
                              {item.fullName}
                              {isSelf ? <span className="rounded bg-slate-100 px-1.5 py-0.5 text-[10px] font-semibold uppercase text-slate-500">You</span> : null}
                            </div>
                            <div className="truncate text-xs text-slate-500">{item.email}</div>
                            {item.phone ? <div className="text-xs text-slate-400">{item.phone}</div> : null}
                          </div>
                        </div>
                      </Td>
                      <Td><RoleBadge role={item.role} /></Td>
                      <Td><StatusBadge status={item.status} /></Td>
                      <Td>
                        {item.role === 'ADMIN' ? <span className="text-xs text-slate-400">Not applicable</span> : <StatusBadge status={item.kycStatus} />}
                      </Td>
                      <Td className="whitespace-nowrap text-xs text-slate-600">{item.lastLoginAt ? formatDateTime(item.lastLoginAt) : 'Never'}</Td>
                      <Td className="whitespace-nowrap text-xs text-slate-600">{formatDateTime(item.createdAt)}</Td>
                      <Td className="text-right">
                        {item.role === 'ADMIN' ? (
                          <span className="text-xs text-slate-400">—</span>
                        ) : item.status === 'ACTIVE' ? (
                          <Button
                            size="sm"
                            variant="danger-soft"
                            icon={UserRoundX}
                            onClick={() => setTarget({ user: item, action: 'deactivate' })}
                          >
                            Deactivate
                          </Button>
                        ) : (
                          <Button
                            size="sm"
                            variant="outline"
                            icon={UserCheck}
                            onClick={() => setTarget({ user: item, action: 'activate' })}
                          >
                            Activate
                          </Button>
                        )}
                      </Td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
        {data ? <Pagination page={data.page} totalPages={data.totalPages} totalElements={data.totalElements} onChange={setPage} /> : null}
      </Card>

      <ConfirmDialog
        open={Boolean(target)}
        title={target?.action === 'activate' ? 'Activate user' : 'Deactivate user'}
        tone={target?.action === 'activate' ? 'primary' : 'danger'}
        confirmLabel={target?.action === 'activate' ? 'Activate account' : 'Deactivate account'}
        loading={mutation.isPending}
        onClose={() => setTarget(null)}
        onConfirm={() => {
          if (target) mutation.mutate(target);
        }}
        message={
          target ? (
            target.action === 'activate' ? (
              <>
                <span className="font-semibold text-slate-800">{target.user.fullName}</span> ({target.user.email}) will regain access to sign in to LendBridge. Existing sessions stay valid until they expire.
              </>
            ) : (
              <>
                <span className="font-semibold text-slate-800">{target.user.fullName}</span> ({target.user.email}) will no longer be able to sign in. Their refresh sessions are revoked immediately and outstanding access expires within minutes. Their financial history is preserved.
              </>
            )
          ) : null
        }
      />
    </div>
  );
}
