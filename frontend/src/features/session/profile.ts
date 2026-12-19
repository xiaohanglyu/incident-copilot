import { asObject, nullableString, requiredString, type Decoder } from '@/api/decoders'

export type UserProfile = {
  id: string
  displayName: string | null
  email: string | null
}

export const decodeUserProfile: Decoder<UserProfile> = (json) => {
  const object = asObject(json, 'profile')
  return {
    id: requiredString(object, 'id'),
    displayName: nullableString(object, 'displayName'),
    email: nullableString(object, 'email'),
  }
}

/** The name to show for a person: display name, then email, then local user ID. */
export function personLabel(person: { displayName: string | null; email: string | null }, id: string): string {
  return person.displayName?.trim() || person.email?.trim() || id
}

export function accountLabel(user: UserProfile): string {
  return personLabel(user, user.id)
}
