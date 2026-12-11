import { useEffect, useState } from 'react'
import { useTaillePagination } from '@/hooks/useTaillePagination'
import { ConfirmDialog } from '@/components/shared/ConfirmDialog'
import { Can } from '@/components/shared/Can'
import { Alert, FlashAlert, Spinner } from '@/components/ui'
import { messageErreur } from '@/constants/messages'
import { ContactPersonnelFormModal, ContactsPersonnelTable } from '../components'
import { useContactsPersonnelList } from '../hooks/useContactsPersonnelList'
import { contactsPersonnelApi } from '../services/administration.service'
import type { CreateContactPersonnelPayload, ContactPersonnel } from '../types'

/** Référentiel des contacts du cabinet (administration). */
export function ContactsPersonnelPage() {
  const PAGE_SIZE = useTaillePagination()
  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<ContactPersonnel | null>(null)
  const [confirmToggle, setConfirmToggle] = useState<{ id: number; actif: boolean } | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)

  const { items, total, totalPages, page, loading, error, setPage, filtre, setFiltre,
    recherche, setRecherche, reload } = useContactsPersonnelList(PAGE_SIZE)

  const actifs = items.filter((c) => c.actif).length

  const handleSave = async (payload: CreateContactPersonnelPayload, id?: number) => {
    if (id != null) await contactsPersonnelApi.update(id, payload)
    else await contactsPersonnelApi.create(payload)
    setModalOpen(false)
    setEditing(null)
    reload()
  }

  const handleToggleActif = async (id: number, actif: boolean) => {
    setActionError(null)
    try {
      await contactsPersonnelApi.setActif(id, actif)
      reload()
    } catch (err) {
      setActionError(messageErreur(err))
    }
  }

  useEffect(() => {
    document.body.classList.add('page-responsables')
    return () => {
      document.body.classList.remove('page-responsables')
    }
  }, [])

  return (
    <div className="app-page responsables-page">
      <header className="page-header page-header-sticky">
        <div>
          <h1>Contacts du personnel</h1>
          <p>
            Enregistrez les contacts du cabinet. Les contacts actifs peuvent être choisis en copie
            des e-mails envoyés manuellement.
          </p>
        </div>
        <div className="actions">
          <Can permission="CONTACT_PERSONNEL_MANAGE">
            <button
              type="button"
              className="btn-primary"
              onClick={() => {
                setEditing(null)
                setModalOpen(true)
              }}
            >
              <svg className="sv" viewBox="0 0 24 24">
                <path d="M12 5v14M5 12h14" />
              </svg>
              Ajouter un contact
            </button>
          </Can>
        </div>
      </header>

      {actionError && (
        <FlashAlert tone="danger" onClose={() => setActionError(null)}>
          {actionError}
        </FlashAlert>
      )}

      <section className="card card-pad">
        <div className="info-grid">
          <div className="info-item"><span>Contacts affichés</span><b>{items.length}</b></div>
          <div className="info-item"><span>Actifs sur la page</span><b>{actifs}</b></div>
          <div className="info-item"><span>Total</span><b>{total}</b></div>
        </div>
      </section>

      <section className="card card-pad">
        <form onSubmit={(e) => e.preventDefault()} className="filters-inline">
          <label className="field filter-field">
            Recherche
            <input
              value={recherche}
              onChange={(e) => setRecherche(e.target.value)}
              placeholder="Nom ou email"
            />
          </label>
          <label className="field filter-field">
            État
            <select value={filtre} onChange={(e) => setFiltre(e.target.value as typeof filtre)}>
              <option value="tous">Tous</option>
              <option value="actifs">Actifs</option>
              <option value="inactifs">Inactifs</option>
            </select>
          </label>
        </form>
      </section>

      <section className="card">
        {loading && items.length === 0 ? (
          <Spinner label="Chargement des contacts…" />
        ) : error ? (
          <div className="card-pad"><Alert tone="danger">{error}</Alert></div>
        ) : (
          <div className="table-scroll-container no-global-scroll">
            <div className="table-wrap">
              <ContactsPersonnelTable
                items={items}
                onEdit={(c) => {
                  setEditing(c)
                  setModalOpen(true)
                }}
                onToggleActif={(id, actif) => setConfirmToggle({ id, actif })}
              />
            </div>
            {total > 0 && (
              <div className="table-footer">
                <span>Affichage de {page * PAGE_SIZE + 1} à {Math.min((page + 1) * PAGE_SIZE, total)} sur {total} contacts</span>
                <div className="pagination">
                  <button type="button" className="pagination-item"
                    onClick={() => setPage(Math.max(0, page - 1))} disabled={page <= 0}>‹</button>
                  {Array.from({ length: totalPages }).map((_, i) => (
                    <button key={i} type="button"
                      className={`pagination-item ${i === page ? 'active' : ''}`}
                      onClick={() => setPage(i)}>{i + 1}</button>
                  ))}
                  <button type="button" className="pagination-item"
                    onClick={() => setPage(Math.min(totalPages - 1, page + 1))}
                    disabled={page >= totalPages - 1}>›</button>
                </div>
              </div>
            )}
          </div>
        )}
      </section>

      <ContactPersonnelFormModal
        open={modalOpen}
        contact={editing}
        onClose={() => {
          setModalOpen(false)
          setEditing(null)
        }}
        onSave={handleSave}
      />

      <ConfirmDialog
        open={confirmToggle !== null}
        titre={confirmToggle?.actif ? 'Activer ce contact ?' : 'Désactiver ce contact ?'}
        message={confirmToggle?.actif
          ? 'Ce contact sera de nouveau proposé en copie des e-mails.'
          : 'Ce contact ne sera plus proposé en copie des e-mails.'}
        confirmer={confirmToggle?.actif ? 'Activer' : 'Désactiver'}
        ton={confirmToggle?.actif ? 'success' : 'danger'}
        onAnnuler={() => setConfirmToggle(null)}
        onConfirmer={() => {
          if (!confirmToggle) return
          const { id, actif } = confirmToggle
          setConfirmToggle(null)
          void handleToggleActif(id, actif)
        }}
      />
    </div>
  )
}
