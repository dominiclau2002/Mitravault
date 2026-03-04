/** @type {import('tailwindcss').Config} */
module.exports = {
  content: ['./index.html', './src/**/*.{js,jsx}'],
  theme: {
    extend: {
      colors: {
        crm: {
          bg: '#070b13',
          surface: '#0f1728',
          surfaceAlt: '#141e33',
          primary: '#3b82c4',
          primaryMuted: '#2f6697',
          border: '#263247',
          text: '#e6edf7',
          textMuted: '#9aa9be',
          success: '#2f8f6b',
          warning: '#b88a2a',
          danger: '#ab3f4f'
        }
      },
      boxShadow: {
        panel: '0 10px 24px rgba(0, 0, 0, 0.25)',
      },
      borderRadius: {
        panel: '12px',
      },
      fontFamily: {
        sans: ['"Segoe UI"', '"Helvetica Neue"', 'Arial', 'sans-serif'],
      },
    },
  },
  plugins: [],
};
