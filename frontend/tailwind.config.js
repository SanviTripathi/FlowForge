/** @type {import('tailwindcss').Config} */
export default {
  content: ["./index.html", "./src/**/*.{js,ts,jsx,tsx}"],
  theme: {
    extend: {
      colors: {
        forge: {
          bg: '#0b0e12', canvas: '#090c10', surface: '#11161c', surfaceHover: '#19212a',
          panel: '#151c24', elevated: '#1b242e', border: '#26313c', borderSubtle: '#1d2731',
          borderHighlight: '#3a4858', text: '#e8edf3', textMuted: '#a0adbb', textDim: '#718093',
          accent: '#6da8ff', accentHover: '#8bbaff', accentSoft: '#172a43',
          success: '#48c99a', warning: '#e6b45c', danger: '#f07878', info: '#6bb9db',
        },
      },
      fontFamily: {
        sans: ['Inter', '-apple-system', 'BlinkMacSystemFont', '"Segoe UI"', 'Roboto', 'Helvetica', 'Arial', 'sans-serif'],
        mono: ['"SFMono-Regular"', 'Consolas', '"Liberation Mono"', 'Menlo', 'monospace'],
      },
      borderRadius: { xl: '0.75rem', '2xl': '1rem' },
      boxShadow: {
        panel: '0 12px 32px rgba(0, 0, 0, 0.22)',
        float: '0 20px 60px rgba(0, 0, 0, 0.38)',
      },
    },
  },
  plugins: [],
};
