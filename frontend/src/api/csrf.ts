import { asObject, requiredString, type Decoder } from './decoders'

export type CsrfToken = {
  headerName: string
  token: string
}

export const decodeCsrfToken: Decoder<CsrfToken> = (json) => {
  const object = asObject(json, 'CSRF token')
  return { headerName: requiredString(object, 'headerName'), token: requiredString(object, 'token') }
}
