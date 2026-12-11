import { useEffect, useState, type ChangeEvent, type FormEvent } from 'react'
import { messageErreur } from '@/constants/messages'
import type { ContactPersonnel, CreateContactPersonnelPayload } from '../types'

interface Props {
  open: boolean
  contact: ContactPersonnel | null
  onClose: () => void
  onSave: (payload: CreateContactPersonnelPayload, id?: number) => Promise<void>
}

const emptyForm = { nom: '', telephone: '', email: '', poste: '', actif: true }
type FormState = typeof emptyForm

/** Modale Ajouter / Modifier un contact du personnel. */
export function ContactPersonnelFormModal({ open, contact, onClose, onSave }: Props) {
  const [form, setForm] = useState<FormState>(emptyForm)
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (!open) {
      // eslint-disable-next-line react-hooks/set-state-in-effect
      setForm(emptyForm)
      setError(null)
      setSaving(false)
      return
    }
    setForm(contact ? {
      nom: contact.nom,
      telephone: contact.telephone ?? '',
      email: contact.email,
      poste: contact.poste ?? '',
      actif: contact.actif,
    } : emptyForm)
    setError(null)
  }, [open, contact])

  if (!open) return null

  const handleChange = (e: ChangeEvent<HTMLInputElement>) => {
    const { name, value, type, checked } = e.target
    setForm((f) => ({ ...f, [name]: type === 'checkbox' ? checked : value }))
  }

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault()
    if (!form.nom.trim() || !form.email.trim()) {
      setError('Le nom et l’email sont obligatoires')
      return
    }
    setSaving(true)
    setError(null)
    try {
      await onSave({
        nom: form.nom.trim(),
        telephone: form.telephone.trim() || null,
        email: form.email.trim(),
        poste: form.poste.trim() || null,
        actif: form.actif,
      }, contact?.id)
    } catch (err) {
      setError(messageErreur(err))
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div
        className="modal-card"
        style={{ maxWidth: 560 }}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label={contact ? 'Modifier un contact' : 'Ajouter un contact'}
      >
        <header className="modal-header">
          <h3 className="modal-title">
            {contact ? 'Modifier le contact' : 'Ajouter un contact'}
          </h3>
          <button type="button" className="btn-ghost" onClick={onClose} aria-label="Fermer">
            ✕
          </button>
        </header>

        <form onSubmit={handleSubmit} className="modal-body">
          {error && <div style={{ color: 'var(--danger)', fontSize: 14 }}>{error}</div>}

          <div className="form-grid">
            <label className="field form-grid__full">
              Nom <span className="required">*</span>
              <input name="nom" value={form.nom} onChange={handleChange} required />
            </label>
            <label className="field">
              Poste
              <input name="poste" value={form.poste} onChange={handleChange} placeholder="Ex. Comptable" />
            </label>
            <label className="field">
              Téléphone
              <input name="telephone" value={form.telephone} onChange={handleChange} placeholder="Ex. 034..." />
            </label>
            <label className="field form-grid__full">
              Email <span className="required">*</span>
              <input type="email" name="email" value={form.email} onChange={handleChange} required />
            </label>
            <label className="field form-grid__full" style={{ flexDirection: 'row', alignItems: 'center' }}>
              <input type="checkbox" name="actif" checked={form.actif} onChange={handleChange} />
              Contact actif
            </label>
          </div>

          <footer className="modal-footer">
            <button type="button" className="btn-ghost" onClick={onClose} disabled={saving}>
              Annuler
            </button>
            <button type="submit" className="btn-primary" disabled={saving}>
              {saving ? 'Enregistrement…' : 'Enregistrer'}
            </button>
          </footer>
        </form>
      </div>
    </div>
  )
}
