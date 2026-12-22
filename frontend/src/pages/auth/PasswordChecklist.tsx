import { Check, Circle } from 'lucide-react';
import { cn } from '@/lib/cn';

const rules: { label: string; test: (value: string) => boolean }[] = [
  { label: '10 to 100 characters long', test: (v) => v.length >= 10 && v.length <= 100 },
  { label: 'Contains an uppercase letter', test: (v) => /[A-Z]/.test(v) },
  { label: 'Contains a lowercase letter', test: (v) => /[a-z]/.test(v) },
  { label: 'Contains a digit', test: (v) => /[0-9]/.test(v) },
  { label: 'Contains a special character', test: (v) => /[^A-Za-z0-9]/.test(v) },
  { label: 'No spaces or whitespace', test: (v) => v.length > 0 && !/\s/.test(v) },
];

export function PasswordChecklist({ password }: { password: string }) {
  return (
    <ul className="grid gap-1.5 rounded-xl border border-slate-200 bg-slate-50/70 p-3.5 text-xs sm:grid-cols-2" aria-label="Password requirements">
      {rules.map((rule) => {
        const passed = rule.test(password);
        return (
          <li key={rule.label} className={cn('flex items-center gap-2', passed ? 'text-emerald-700' : 'text-slate-500')}>
            {passed ? <Check className="h-3.5 w-3.5 shrink-0" aria-hidden /> : <Circle className="h-3 w-3 shrink-0 text-slate-300" aria-hidden />}
            <span>{rule.label}</span>
          </li>
        );
      })}
    </ul>
  );
}
