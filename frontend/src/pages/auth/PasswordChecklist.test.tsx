import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import { PasswordChecklist } from '@/pages/auth/PasswordChecklist';

function ruleRow(label: string) {
  return screen.getByText(label).closest('li') as HTMLLIElement;
}

describe('PasswordChecklist', () => {
  it('shows every rule as failing for an empty password', () => {
    render(<PasswordChecklist password="" />);
    expect(screen.getByLabelText('Password requirements')).toBeInTheDocument();
    expect(ruleRow('10 to 100 characters long').className).toContain('text-slate-500');
    expect(ruleRow('Contains an uppercase letter').className).toContain('text-slate-500');
    expect(ruleRow('No spaces or whitespace').className).toContain('text-slate-500');
  });

  it('marks each satisfied rule independently', () => {
    const { rerender } = render(<PasswordChecklist password="Member@2026!" />);
    for (const label of [
      '10 to 100 characters long',
      'Contains an uppercase letter',
      'Contains a lowercase letter',
      'Contains a digit',
      'Contains a special character',
      'No spaces or whitespace',
    ]) {
      expect(ruleRow(label).className, label).toContain('text-emerald-700');
    }

    rerender(<PasswordChecklist password="Member2026" />);
    expect(ruleRow('10 to 100 characters long').className).toContain('text-emerald-700');
    expect(ruleRow('Contains an uppercase letter').className).toContain('text-emerald-700');
    expect(ruleRow('Contains a lowercase letter').className).toContain('text-emerald-700');
    expect(ruleRow('Contains a digit').className).toContain('text-emerald-700');
    expect(ruleRow('Contains a special character').className).toContain('text-slate-500');
    expect(ruleRow('No spaces or whitespace').className).toContain('text-emerald-700');

    rerender(<PasswordChecklist password="Member@ 2026" />);
    expect(ruleRow('Contains a special character').className).toContain('text-emerald-700');
    expect(ruleRow('No spaces or whitespace').className).toContain('text-slate-500');
  });
});
