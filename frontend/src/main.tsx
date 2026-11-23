import '@fontsource-variable/inter';
import '@fontsource-variable/manrope';
import '@fontsource-variable/unbounded';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { RouterProvider } from 'react-router';
import { router } from './app/router';
import { AuthProvider } from './auth/AuthProvider';
import { BookingProvider } from './shared/booking/BookingProvider';
import { I18nProvider } from './shared/i18n/I18nProvider';
import './styles/base.css';

const root = document.getElementById('root');
if (!root) {
  throw new Error('#root element is missing in index.html');
}

createRoot(root).render(
  <StrictMode>
    <I18nProvider>
      <AuthProvider>
        <BookingProvider>
          <RouterProvider router={router} />
        </BookingProvider>
      </AuthProvider>
    </I18nProvider>
  </StrictMode>,
);
