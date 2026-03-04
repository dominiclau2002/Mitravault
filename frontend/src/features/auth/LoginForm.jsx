import { useState } from 'react';
import Button from '../../components/common/Button';
import Input from '../../components/common/Input';
import Alert from '../../components/feedback/Alert';
import { validateLoginPayload, hasErrors } from '../../utils/validators';

const initialForm = {
  email: '',
  password: '',
};

function LoginForm({ onSubmit, loading }) {
  const [form, setForm] = useState(initialForm);
  const [errors, setErrors] = useState({});
  const [serverError, setServerError] = useState('');

  const handleChange = (event) => {
    const { name, value } = event.target;
    setForm((prev) => ({ ...prev, [name]: value }));
  };

  const validate = () => {
    const nextErrors = validateLoginPayload(form);
    setErrors(nextErrors);
    return !hasErrors(nextErrors);
  };

  const handleSubmit = async (event) => {
    event.preventDefault();
    setServerError('');

    if (!validate()) {
      return;
    }

    try {
      await onSubmit(form);
    } catch (error) {
      setServerError(error.message || 'Unable to sign in.');
    }
  };

  return (
    <form className="space-y-4" onSubmit={handleSubmit} noValidate>
      <Alert tone="danger" message={serverError} />
      <Input
        id="login-email"
        name="email"
        label="Email"
        type="email"
        autoComplete="username"
        placeholder="your@email.com"
        value={form.email}
        onChange={handleChange}
        error={errors.email}
        aria-label="Email"
      />
      <Input
        id="login-password"
        name="password"
        label="Password"
        type="password"
        autoComplete="current-password"
        placeholder="Enter password"
        value={form.password}
        onChange={handleChange}
        error={errors.password}
        aria-label="Password"
      />

      <Button className="w-full" type="submit" loading={loading}>
        Sign In
      </Button>
    </form>
  );
}

export default LoginForm;
