import { useCallback } from 'react';
import { useNavigate } from 'react-router';
import { useAuth } from '../auth/context';
import { useBooking } from '../shared/booking/context';
import { paths } from './paths';

/** Logs out (never fails), forgets the chosen seats and always goes to the home page. */
export function useLogout() {
  const { logout } = useAuth();
  const booking = useBooking();
  const navigate = useNavigate();
  return useCallback(() => {
    booking.clear();
    void logout().finally(() => navigate(paths.home, { replace: true }));
  }, [booking, logout, navigate]);
}
