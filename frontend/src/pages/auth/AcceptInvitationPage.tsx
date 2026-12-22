import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { CalendarClock, CheckCircle2, Mail, ShieldCheck, UserPlus } from 'lucide-react';
import { AuthShell } from '@/pages/auth/AuthShell';
import { Alert, Badge, Button, DetailItem, Field, Input, Spinner } from '@/components/ui';
import { PasswordChecklist } from '@/pages/auth/PasswordChecklist';
import { api } from '@/lib/api';
import { errorMessage, toApiError } from '@/lib/errors';
import { passwordSatisfiesPolicy, ROLE_LABEL } from '@/lib/constants';
import { formatDateTime } from '@/lib/format';
import type { InvitationPreviewResponse } from '@/types/api';

const schema = z
  .object({
    password: z.string().min(1, 'Password is required').max(100, 'Password must be at most 100 characters'),
    confirmPassword: z.string().min(1, 'Please confirm the password'),
  })
  .refine((values) => passwordSatisfiesPolicy(values.password), {
    path: ['password'],
    message: 'Password does not meet all the password policy requirements.',
  })
  .refine((values) => values.password === values.confirmPassword, {
    path: ['confirmPassword'],
    message: 'Passwords do not match.',
  });

type FormValues = z.infer<typeof schema>;

export function AcceptInvitationPage() {
  const [searchParams] = useSearchParams();
  const token = searchParams.get('token') ?? '';
  const [accepted, setAccepted] = useState(false);
  const [serverError, setServerError] = useState<string | null>(null);

  const previewQuery = useQuery({
    queryKey: ['invitation-preview', token],
    enabled: Boolean(token),
    retry: false,
    queryFn: async () => (await api.get<InvitationPreviewResponse>('/auth/invitation', { params: { token } })).data,
  });

  const {
    register,
    handleSubmit,
    watch,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { password: '', confirmPassword: '' } });
  const password = watch('password');

  const acceptMutation = useMutation({
    mutationFn: async (values: FormValues) => {
      await api.post('/auth/accept-invitation', { token, password: values.password });
    },
    onSuccess: () => setAccepted(true),
    onError: (error) => setServerError(errorMessage(error, 'Unable to accept the invitation.')),
  });

  const onSubmit = (values: FormValues) => {
    setServerError(null);
    acceptMutation.mutate(values);
  };

  if (!token) {
    return (
      <AuthShell title="Invitation link required" subtitle="Open the complete invitation link you received to continue.">
        <Alert variant="warning" title="No invitation token found">
          The link you opened does not contain an invitation token. Please use the most recent invitation you received, or contact your LendBridge administrator.
        </Alert>
      </AuthShell>
    );
  }

  if (previewQuery.isLoading) {
    return (
      <AuthShell title="Checking your invitation" subtitle="Please wait while we validate the link.">
        <div className="flex items-center justify-center gap-2 py-10 text-sm text-slate-500">
          <Spinner /> Validating invitation…
        </div>
      </AuthShell>
    );
  }

  if (previewQuery.isError) {
    const apiError = toApiError(previewQuery.error);
    const expired = apiError.status === 410;
    return (
      <AuthShell title="Invitation not valid" subtitle="This invitation cannot be used.">
        <div className="space-y-5">
          <Alert variant="danger" title={expired ? 'Invitation expired or already used' : 'Invitation not found'}>
            {expired
              ? 'This invitation has expired, was revoked or has already been accepted. Ask your LendBridge administrator to send a new invitation.'
              : 'We could not find an invitation for this link. Check that you copied the full link, or ask your administrator for a new invitation.'}
          </Alert>
          <Link to="/login" className="block">
            <Button variant="outline" className="w-full">Go to sign in</Button>
          </Link>
        </div>
      </AuthShell>
    );
  }

  const preview = previewQuery.data;

  if (!preview) {
    return (
      <AuthShell title="Invitation not found" subtitle="This invitation cannot be used.">
        <Alert variant="danger" title="Invitation not found">
          We could not load the invitation details. Please use the most recent invitation link you received, or contact your LendBridge administrator.
        </Alert>
      </AuthShell>
    );
  }

  if (accepted) {
    return (
      <AuthShell title="Your account is ready" subtitle="The invitation has been accepted and your password is set.">
        <div className="space-y-5">
          <div className="flex justify-center">
            <div className="flex h-14 w-14 items-center justify-center rounded-2xl bg-emerald-50 text-emerald-600">
              <CheckCircle2 className="h-7 w-7" aria-hidden />
            </div>
          </div>
          <Alert variant="success" title="Welcome to LendBridge">
            You can now sign in with your email address and the password you just created.
          </Alert>
          <Link to="/login" className="block">
            <Button className="w-full" size="lg">Sign in to your account</Button>
          </Link>
        </div>
      </AuthShell>
    );
  }

  return (
    <AuthShell
      title="Accept your invitation"
      subtitle="You have been invited to join LendBridge. Review the details below and create your password."
      footer={
        <Link to="/login" className="font-medium text-brand-600 hover:text-brand-700">
          Already have an account? Sign in
        </Link>
      }
    >
      <div className="mb-6 rounded-2xl border border-slate-200 bg-slate-50/70 p-4">
        <dl className="grid grid-cols-2 gap-x-4 gap-y-3">
          <DetailItem label="Name">{preview.name}</DetailItem>
          <DetailItem label="Role">
            <Badge tone={preview.role === 'ADMIN' ? 'purple' : preview.role === 'FUNDS_PROVIDER' ? 'info' : 'success'}>
              {ROLE_LABEL[preview.role]}
            </Badge>
          </DetailItem>
          <DetailItem label="Email">
            <span className="inline-flex items-center gap-1.5 break-all"><Mail className="h-3.5 w-3.5 text-slate-400" aria-hidden />{preview.email}</span>
          </DetailItem>
          <DetailItem label="Expires">
            <span className="inline-flex items-center gap-1.5"><CalendarClock className="h-3.5 w-3.5 text-slate-400" aria-hidden />{formatDateTime(preview.expiresAt)}</span>
          </DetailItem>
        </dl>
      </div>

      <form onSubmit={handleSubmit(onSubmit)} className="space-y-5" noValidate>
        {serverError ? <Alert variant="danger" title="Could not accept invitation">{serverError}</Alert> : null}
        <Field label="Create password" htmlFor="password" error={errors.password?.message} required>
          <Input id="password" type="password" autoComplete="new-password" invalid={Boolean(errors.password)} {...register('password')} />
        </Field>
        <PasswordChecklist password={password} />
        <Field label="Confirm password" htmlFor="confirmPassword" error={errors.confirmPassword?.message} required>
          <Input id="confirmPassword" type="password" autoComplete="new-password" invalid={Boolean(errors.confirmPassword)} {...register('confirmPassword')} />
        </Field>
        <div className="flex items-start gap-2 text-xs text-slate-500">
          <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-slate-400" aria-hidden />
          Your email address and role are fixed by the invitation and cannot be changed afterwards.
        </div>
        <Button type="submit" size="lg" className="w-full" loading={isSubmitting || acceptMutation.isPending} icon={UserPlus}>
          Create account
        </Button>
      </form>
    </AuthShell>
  );
}
