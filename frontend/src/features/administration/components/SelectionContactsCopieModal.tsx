import { useState } from 'react'
import { useApi } from '@/hooks/useApi'
import { contactsPersonnelApi } from '../services/administration.service'
import type { ContactPersonnel } from '../types'

interface Props {
  open: boolean
  titre?: string
  message?: string
  envoiEnCours?: boolean
  onAnnuler: () => void
  onConfirmer: (ids: number[]) => void
}

/**
 * Modale affichée avant un envoi d'e-mail manuel : sélection des contacts du
 * cabinet (actifs) à ajouter en copie, en plus du responsable client.
 */
export function SelectionContactsCopieModal({
  open,
  titre = 'Ajouter des copies',
  message = 'Sélectionnez les personnels du cabinet à mettre en copie de cet e-mail.',
  envoiEnCours = false,
  onAnnuler,
  onConfirmer,
}: Props) {
  const [selection, setSelection] = useState<Set<number>>(new Set())
  const [vueOuverte, setVueOuverte] = useState(false)
  const { data, loading } = useApi<ContactPersonnel[]>(
    () => (open ? contactsPersonnelApi.listActifs().catch(() => []) : Promise.resolve([])),
    [open],
  )

  if (open !== vueOuverte) {
    setVueOuverte(open)
    if (open) setSelection(new Set())
  }

  if (!open) return null

  const contacts = data ?? []

  const basculer = (id: number) => {
    setSelection((precedent) => {
      const suivant = new Set(precedent)
      if (suivant.has(id)) suivant.delete(id)
      else suivant.add(id)
      return suivant
    })
  }

  return (
    <div className="modal-backdrop" onClick={onAnnuler}>
      <div
        className="modal-card"
        style={{ maxWidth: 520 }}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label={titre}
      >
        <header className="modal-header">
          <h3 className="modal-title">{titre}</h3>
          <button type="button" className="btn-ghost" onClick={onAnnuler} aria-label="Fermer">
            ✕
          </button>
        </header>
        <div className="modal-body">
          <p className="section-note">{message}</p>
          {loading && contacts.length === 0 && (
            <p className="text-muted">Chargement des contacts…</p>
          )}
          {!loading && contacts.length === 0 && (
            <p className="text-muted">Aucun contact actif du cabinet n'est enregistré.</p>
          )}
          <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
            {contacts.map((contact) => (
              <label
                key={contact.id}
                style={{ display: 'flex', alignItems: 'center', gap: 10, fontSize: 14 }}
              >
                <input
                  type="checkbox"
                  checked={selection.has(contact.id)}
                  onChange={() => basculer(contact.id)}
                />
                <span>
                  <b>{contact.nom}</b>
                  {contact.poste && <span className="text-secondary"> — {contact.poste}</span>}
                  <span className="text-secondary"> · {contact.email}</span>
                </span>
              </label>
            ))}
          </div>
          <footer className="modal-footer">
            <button type="button" className="btn-ghost" onClick={onAnnuler} disabled={envoiEnCours}>
              Annuler
            </button>
            <button
              type="button"
              className="btn-primary"
              disabled={envoiEnCours}
              onClick={() => onConfirmer(Array.from(selection))}
            >
              {envoiEnCours
                ? 'Envoi…'
                : selection.size === 0
                  ? 'Envoyer sans copie'
                  : `Envoyer avec ${selection.size} copie${selection.size > 1 ? 's' : ''}`}
            </button>
          </footer>
        </div>
      </div>
    </div>
  )
}
