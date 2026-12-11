import { Can } from '@/components/shared/Can'
import type { ContactPersonnel } from '../types'

interface Props {
  items: ContactPersonnel[]
  loading?: boolean
  onEdit: (contact: ContactPersonnel) => void
  onToggleActif: (id: number, actif: boolean) => void
}

/** Tableau des contacts du personnel du cabinet. */
export function ContactsPersonnelTable({ items, loading = false, onEdit, onToggleActif }: Props) {
  if (loading) return <div className="card-pad text-muted">Chargement des contacts…</div>
  if (items.length === 0)
    return <div className="card-pad text-muted">Aucun contact trouvé.</div>

  return (
    <table className="table">
      <thead>
        <tr>
          <th>Nom</th>
          <th>Poste</th>
          <th>Téléphone</th>
          <th>Email</th>
          <th>État</th>
          <th>Actions</th>
        </tr>
      </thead>
      <tbody>
        {items.map((c) => (
          <tr key={c.id}>
            <td className="fw-700">{c.nom}</td>
            <td>{c.poste ?? '—'}</td>
            <td>{c.telephone ?? '—'}</td>
            <td>{c.email}</td>
            <td>
              {c.actif ? (
                <span className="pill ok">Actif</span>
              ) : (
                <span className="pill wt">Inactif</span>
              )}
            </td>
            <td>
              <Can permission="CONTACT_PERSONNEL_MANAGE">
                <div className="table-actions">
                  <button type="button" className="btn-link" onClick={() => onEdit(c)}>
                    Modifier
                  </button>
                  {c.actif ? (
                    <button
                      type="button"
                      className="btn-link danger"
                      onClick={() => onToggleActif(c.id, false)}
                    >
                      Désactiver
                    </button>
                  ) : (
                    <button
                      type="button"
                      className="btn-link success"
                      onClick={() => onToggleActif(c.id, true)}
                    >
                      Activer
                    </button>
                  )}
                </div>
              </Can>
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
