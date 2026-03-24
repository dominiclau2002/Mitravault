import { useState } from 'react';
import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import Button from '../../components/common/Button';
import Alert from '../../components/feedback/Alert';
import {
  ACCOUNT_STATUS_OPTIONS,
  ACCOUNT_TYPE_OPTIONS,
  CURRENCY_OPTIONS,
  formatEnumLabel,
} from './accountEnums';

const initialForm = {
  accountType: ACCOUNT_TYPE_OPTIONS[1],
  accountStatus: ACCOUNT_STATUS_OPTIONS[0],
  currency: 'SGD',
  initialDeposit: '0',
  branchID: '1',
};

function CreateAccountForm({ onSubmit, loading }) {
  const [form, setForm] = useState(initialForm);
  const [submitError, setSubmitError] = useState('');

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const handleSubmit = async (event) => {
    event.preventDefault();
    setSubmitError('');

    try {
      await onSubmit({
        accountType: form.accountType,
        accountStatus: form.accountStatus,
        currency: form.currency,
        initialDeposit: Number(form.initialDeposit || 0),
        branchID: Number(form.branchID || 1),
      });
      setForm(initialForm);
    } catch (error) {
      setSubmitError(error?.message || 'Failed to create account.');
    }
  };

  return (
    <form className="space-y-4" onSubmit={handleSubmit} noValidate>
      <Alert tone="danger" title="Unable to create account" message={submitError} />

      <div className="grid gap-3 sm:grid-cols-2">
        <Select
          id="create-account-type"
          name="accountType"
          label="Account Type *"
          value={form.accountType}
          onChange={handleChange}
          options={ACCOUNT_TYPE_OPTIONS.map((value) => ({ label: formatEnumLabel(value), value }))}
          aria-label="Account type"
        />
        <Select
          id="create-account-status"
          name="accountStatus"
          label="Status *"
          value={form.accountStatus}
          onChange={handleChange}
          options={ACCOUNT_STATUS_OPTIONS.map((value) => ({ label: formatEnumLabel(value), value }))}
          aria-label="Account status"
        />
        <Select
          id="create-account-currency"
          name="currency"
          label="Currency *"
          value={form.currency}
          onChange={handleChange}
          options={CURRENCY_OPTIONS.map((value) => ({ label: value, value }))}
          aria-label="Account currency"
        />
        <Input
          id="create-account-branch-id"
          name="branchID"
          type="number"
          min="1"
          step="1"
          label="Branch ID *"
          value={form.branchID}
          onChange={handleChange}
          aria-label="Branch ID"
        />
      </div>

      <Input
        id="create-account-initial-deposit"
        name="initialDeposit"
        type="number"
        min="0"
        step="0.01"
        label="Initial Deposit *"
        value={form.initialDeposit}
        onChange={handleChange}
        aria-label="Initial deposit"
      />

      <div className="flex justify-end">
        <Button type="submit" loading={loading}>
          Create Account
        </Button>
      </div>
    </form>
  );
}

export default CreateAccountForm;
