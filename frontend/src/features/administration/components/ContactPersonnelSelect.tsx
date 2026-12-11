import { useApi } from '@/hooks/useApi'
import { contactsPersonnelApi } from '../services/administration.service'
import type { ContactPersonnel } from '../types'

interface Props {
  value: number | null
  onChange: (id: number | null) => void
  disabled?: boolean
}

/** Sélection d'un contact actif du cabinet à ajouter en copie d'un e-mail. */
export function ContactPersonnelSelect({ value, onChange, disabled = false }: Props) {
  const { data } = useApi<ContactPersonnel[]>(
    () => contactsPersonnelApi.listActifs().catch(() => []),
    [],
  )
  const contacts = data ?? []
  if (contacts.length === 0) return null

  return (
    <select
      className="input"
      aria-label="Copie au personnel du cabinet"
      title="Ajouter un contact du cabinet en copie de l'e-mail"
      value={value ?? ''}
      disabled={disabled}
      onChange={(e) => onChange(e.target.value ? Number(e.target.value) : null)}
    >
      <option value="">Aucune copie au personnel</option>
      {contacts.map((c) => (
        <option key={c.id} value={c.id}>
          {c.nom}{c.poste ? ` — ${c.poste}` : ''}
        </option>
      ))}
    </select>
  )
}
