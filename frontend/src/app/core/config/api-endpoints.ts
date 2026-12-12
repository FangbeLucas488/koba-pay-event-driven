/**
 * Single source of truth for every backend route used by the front-end.
 * Paths are relative to `AppConfigService.apiUrl`, which ends with `/api/v1`,
 * except the identity paths, which are relative to the gateway root.
 * The gateway routes using the service id, then forwards the remaining path
 * to the matching Spring controller.
 */
const USER_WALLET = '/user-wallet-service';
export const TRANSACTION = '/transaction-management-service';
// Keycloak endpoints reached through the gateway (it only forwards the request): login and refresh share the token
// endpoint (only the grant type differs), logout ends the Keycloak session.
const IDENTITY = '/identity-service';

export const API_ENDPOINTS = {
  auth: {
    // Login, refresh and logout are handled by Keycloak; only registration goes through User Wallet Service.
    login: `${IDENTITY}/token`,
    register: `${USER_WALLET}/auth/register`,
    refresh: `${IDENTITY}/token`,
    logout: `${IDENTITY}/logout`,
    me: `${USER_WALLET}/auth/me`,
  },
  users: {
    collection: `${USER_WALLET}/users`,
    byId: (userId: number) => `${USER_WALLET}/users/${userId}`,
  },
  wallets: {
    collection: `${USER_WALLET}/wallets`,
    byId: (walletId: number) => `${USER_WALLET}/wallets/${walletId}`,
    byOwner: (userId: number) => `${USER_WALLET}/wallets/users/${userId}`,
    // byPhone: `${USER_WALLET}/wallets/phone`, // Endpoint HTTP inutilise; lookup interne uniquement.
    balance: (walletId: number) => `${USER_WALLET}/wallets/${walletId}/balance`,
    // This history endpoint is restricted to administrators by the backend.
    transactions: (walletId: number) => `${TRANSACTION}/transactions/wallet/${walletId}`,
  },
  transactions: {
    collection: `${TRANSACTION}/transactions`,
    me: `${TRANSACTION}/transactions/me`, // GET = my history, POST = deposit / withdrawal
    byId: (transactionId: number) => `${TRANSACTION}/transactions/${transactionId}`,
    byReference: (reference: string) => `${TRANSACTION}/transactions/reference/${reference}`,
  },
  transfers: {
    collection: `${TRANSACTION}/transfers`,
    reversal: (transferReference: string) =>
      `${TRANSACTION}/transfers/${transferReference}/reversal`,
  },
  admin: {
    dashboard: '/admin/dashboard',
  },
} as const;
