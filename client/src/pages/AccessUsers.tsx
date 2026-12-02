import { useMemo, useState } from 'react'
import { api, ifVersion } from '../api.ts'
import { usePermissions } from '../auth/usePermissions.ts'
import CrudPage from '../components/CrudPage.tsx'
import type { Column } from '../components/DataTable.tsx'
import type { FieldConfig } from '../components/EntityFormModal.tsx'
import StatusBadge from '../components/StatusBadge.tsx'
import { useCrud } from '../hooks/useCrud.ts'
import {
  roleSchema,
  userInputSchema,
  userSchema,
  type RoleRecord,
  type UserFormValues,
  type UserInput,
  type UserRecord,
} from '../schemas/access.ts'
import { apiErrorMessage } from '../utils/apiError.ts'

// A user added here is approved from the start; untick the box to hold them back.
const emptyValues: UserFormValues = {
  firstName: '',
  lastName: '',
  email: '',
  password: '',
  roleId: '',
  approved: 'true',
}

export default function AccessUsers() {
  // Only used to name and offer roles, so a failure here just leaves the dropdown empty.
  const { items: roles } = useCrud<RoleRecord>('/api/access/roles', { schema: roleSchema })
  const { can } = usePermissions()

  // Bumped after approving / withdrawing approval so the list reloads.
  const [refreshKey, setRefreshKey] = useState(0)
  const [approvalError, setApprovalError] = useState<string | null>(null)

  async function setApproval(user: UserRecord, approved: boolean) {
    setApprovalError(null)
    try {
      await api.put(`/api/users/${user.id}/approval`, { approved }, ifVersion(user.version))
      setRefreshKey((k) => k + 1)
    } catch (err) {
      setApprovalError(apiErrorMessage(err))
    }
  }

  const columns = useMemo<Column<UserRecord>[]>(
    () => [
      {
        key: 'name',
        header: 'Name',
        render: (u) => `${u.firstName} ${u.lastName}`,
        searchValue: (u) => `${u.firstName} ${u.lastName}`,
      },
      { key: 'email', header: 'Email' },
      {
        key: 'role',
        header: 'Role',
        render: (u) => <span className="capitalize">{u.roleName ?? 'No role'}</span>,
        searchValue: (u) => u.roleName,
      },
      {
        key: 'approved',
        header: 'Access',
        render: (u) => <StatusBadge status={u.approved ? 'APPROVED' : 'PENDING'} />,
        searchValue: (u) => (u.approved ? 'approved' : 'pending'),
      },
    ],
    [],
  )

  const fields = useMemo<FieldConfig<UserFormValues>[]>(
    () => [
      { name: 'firstName', label: 'First name' },
      { name: 'lastName', label: 'Last name' },
      { name: 'email', label: 'Email' },
      { name: 'password', label: 'Password (8+ characters; leave blank to keep the current one)', type: 'password' },
      {
        name: 'roleId',
        label: 'Role',
        type: 'select',
        placeholder: 'Select a role',
        options: roles.map((r) => ({ value: r.id, label: r.name })),
      },
      { name: 'approved', label: 'Approved (only approved users can sign in)', type: 'checkbox' },
    ],
    [roles],
  )

  return (
    <CrudPage<UserRecord, UserFormValues, UserInput>
      title="Users"
      subtitle="Who can sign in, and the role that decides what they can do."
      singular="user"
      resource="/api/users"
      schema={userSchema}
      columns={columns}
      fields={fields}
      inputSchema={userInputSchema}
      emptyValues={emptyValues}
      toFormValues={(u) => ({
        firstName: u.firstName,
        lastName: u.lastName,
        email: u.email,
        password: '',
        roleId: u.roleId ?? '',
        approved: u.approved ? 'true' : 'false',
      })}
      itemName={(u) => u.email}
      permissionResource="users"
      // Admin accounts cannot be deleted (the server refuses too); change their role first.
      canDeleteRow={(u) => u.roleName?.toLowerCase() !== 'admin'}
      searchPlaceholder="Search users…"
      refreshKey={refreshKey}
      notice={approvalError}
      rowActions={(u) =>
        can('users:update') && (
          <button
            type="button"
            onClick={() => void setApproval(u, !u.approved)}
            className={`text-sm font-medium hover:underline ${u.approved ? 'text-amber-600' : 'text-green-600'}`}
          >
            {u.approved ? 'Revoke' : 'Approve'}
          </button>
        )
      }
    />
  )
}
