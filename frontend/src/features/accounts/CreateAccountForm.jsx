import { useState } from 'react';
import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import Button from '../../components/common/Button';
import { ACCOUNT_TYPES, CURRENCIES } from '../../utils/constants';

const initialForm = {
  type: ACCOUNT_TYPES[0],
  currency: CURRENCIES[0],
  initialDeposit: '0',
};

function CreateAccountForm({ onSubmit, loading }) {
  const [form, setForm] = useState(initialForm);

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const handleSubmit = async (event) => {
    event.preventDefault();
    await onSubmit({ ...form, initialDeposit: Number(form.initialDeposit || 0) });
    setForm(initialForm);
  };

  return (
    <form className="grid gap-3 md:grid-cols-4" onSubmit={handleSubmit}>
      <Select
        id="account-type"
        name="type"
        label="Type"
        value={form.type}
        onChange={handleChange}
        options={ACCOUNT_TYPES.map((type) => ({ label: type.replace('_', ' '), value: type }))}
        aria-label="Account type"
      />
      <Select
        id="account-currency"
        name="currency"
        label="Currency"
        value={form.currency}
        onChange={handleChange}
        options={CURRENCIES.map((currency) => ({ label: currency, value: currency }))}
        aria-label="Account currency"
      />
      <Input
        id="account-deposit"
        name="initialDeposit"
        type="number"
        min="0"
        step="0.01"
        label="Initial Deposit"
        value={form.initialDeposit}
        onChange={handleChange}
        aria-label="Initial deposit"
      />
      <div className="flex items-end">
        <Button type="submit" className="w-full" loading={loading}>
          Create Account
        </Button>
      </div>
    </form>
  );
}

export default CreateAccountForm;
