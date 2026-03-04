import { useMemo, useState } from 'react';
import Input from '../../components/common/Input';
import TextArea from '../../components/common/TextArea';
import Button from '../../components/common/Button';
import { validateClientPayload, hasErrors } from '../../utils/validators';

const defaultForm = {
  fullName: '',
  nric: '',
  email: '',
  phone: '',
  address: '',
  dob: '',
};

function CreateClientForm({ initialValues, onSubmit, loading, submitLabel = 'Save Client', onCancel }) {
  const [form, setForm] = useState(initialValues || defaultForm);
  const [errors, setErrors] = useState({});

  const isValid = useMemo(() => !hasErrors(validateClientPayload(form)), [form]);

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const handleSubmit = async (event) => {
    event.preventDefault();

    const nextErrors = validateClientPayload(form);
    setErrors(nextErrors);

    if (hasErrors(nextErrors)) {
      return;
    }

    await onSubmit(form);
  };

  return (
    <form className="space-y-4" onSubmit={handleSubmit} noValidate>
      <section className="grid gap-3 md:grid-cols-2">
        <Input
          id="client-full-name"
          name="fullName"
          label="Full Name"
          value={form.fullName}
          onChange={handleChange}
          error={errors.fullName}
          aria-label="Client full name"
        />
        <Input
          id="client-nric"
          name="nric"
          label="NRIC"
          value={form.nric}
          onChange={handleChange}
          error={errors.nric}
          aria-label="Client NRIC"
        />
        <Input
          id="client-email"
          name="email"
          label="Email"
          type="email"
          value={form.email}
          onChange={handleChange}
          error={errors.email}
          aria-label="Client email"
        />
        <Input
          id="client-phone"
          name="phone"
          label="Phone"
          value={form.phone}
          onChange={handleChange}
          error={errors.phone}
          aria-label="Client phone"
        />
        <Input
          id="client-dob"
          name="dob"
          label="Date of Birth"
          type="date"
          value={form.dob}
          onChange={handleChange}
          error={errors.dob}
          aria-label="Client date of birth"
        />
      </section>

      <section>
        <TextArea
          id="client-address"
          name="address"
          label="Address"
          rows={3}
          value={form.address}
          onChange={handleChange}
          error={errors.address}
          aria-label="Client address"
        />
      </section>

      <div className="flex flex-wrap justify-end gap-2">
        {onCancel ? (
          <Button type="button" variant="ghost" onClick={onCancel}>
            Cancel
          </Button>
        ) : null}
        <Button type="submit" loading={loading} disabled={!isValid}>
          {submitLabel}
        </Button>
      </div>
    </form>
  );
}

export default CreateClientForm;
