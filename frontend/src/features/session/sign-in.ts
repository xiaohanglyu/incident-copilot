const registrationId = import.meta.env.VITE_OIDC_REGISTRATION_ID ?? 'keycloak'

/** Where the browser starts the backend's OIDC sign-in. The backend sends it back to /. */
export const SIGN_IN_PATH = `/oauth2/authorization/${registrationId}`
