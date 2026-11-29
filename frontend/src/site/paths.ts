/** All addresses of the site in one place. */
export const paths = {
  home: '/',
  event: (id: number) => `/events/${id}`,
  seats: (id: number) => `/events/${id}/seats`,
  checkout: (id: number) => `/events/${id}/checkout`,
  ticket: (id: string) => `/tickets/${id}`,
  login: '/login',
  register: '/register',
  account: '/account',
  changePassword: '/change-password',
};
