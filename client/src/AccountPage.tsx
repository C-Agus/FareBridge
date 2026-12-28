import { AccountData } from './AccountData'
import type { Role, User } from './api'

const ROLES: Record<Role, string> = {
  RIDER: 'Rider',
  OPERATOR_STAFF: 'Operator staff',
  PLATFORM_ADMIN: 'Platform admin',
}

const itself = (user: User) => user

/** Who is signed in. */
export function AccountPage() {
  return (
    <AccountData heading="Your account" loading="Loading your account…" load={itself}>
      {(user) => (
        <dl className="details">
          <div>
            <dt>Name</dt>
            <dd>{user.name}</dd>
          </div>
          <div>
            <dt>Email</dt>
            <dd>{user.email}</dd>
          </div>
          <div>
            <dt>Account type</dt>
            <dd>{ROLES[user.role]}</dd>
          </div>
        </dl>
      )}
    </AccountData>
  )
}
