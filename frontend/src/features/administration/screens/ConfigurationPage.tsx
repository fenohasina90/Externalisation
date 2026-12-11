import { useMemo, useState } from 'react'
import { Alert, FlashAlert, Spinner } from '@/components/ui'
import { useApi } from '@/hooks/useApi'
import { configurationApi, contactsPersonnelApi } from '../services/administration.service'
import type { ApplicationConfiguration, ContactPersonnel } from '../types'

interface SectionDef {
  /** Identifiant d'ancre pour la navigation latérale. */
  id: string
  // icone: string
  titre: string
  sousTitre: string
  cles: string[]
}

const SECTIONS: SectionDef[] = [
  {
    id: 'application',
    // icone: '',
    titre: 'Application',
    sousTitre: 'Identité de l’application.',
    cles: ['NOM_APPLICATION', 'DEVISE'],
  },
  {
    id: 'emails',
    // icone: '✉️',
    titre: 'E-mails de paiement et signature',
    sousTitre:
      'Contacts du personnel à mettre en copie de l’e-mail automatique envoyé après un paiement, et signature ajoutée à tous les e-mails. Les envois manuels choisissent leurs copies au moment de l’envoi.',
    cles: ['COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS', 'SIGNATURE_EMAIL'],
  },
  {
    id: 'alertes',
    // icone: '🔔',
    titre: 'Alertes paiements',
    sousTitre:
      'Retards de paiement et rappel de création de la facture mensuelle. Toutes les valeurs sont exprimées en jours.',
    cles: [
          'JOURS_RETARD_PRESTATION_DEBOURS',
      'JOURS_RETARD_ABONNEMENT',
      'JOUR_CREATION_FACTURE_MENSUELLE',
      'JOURS_RAPPEL_AVANT_CREATION_MENSUELLE',
      'TAUX_TVA',
    ],
  },
  {
    id: 'sauvegarde',
    // icone: '💾',
    titre: 'Sauvegarde automatique',
    sousTitre: 'Heure quotidienne d’exécution de la sauvegarde automatique de la base.',
    cles: ['HEURE_SAUVEGARDE_AUTOMATIQUE'],
  },
  {
    id: 'pagination',
    // icone: '📄',
    titre: 'Pagination',
    sousTitre: 'Nombre de lignes affichées par page dans les tableaux.',
    cles: ['PAGINATION_TAILLE_DEFAUT', 'PAGINATION_FACTURATION'],
  },
  {
    id: 'technique',
    // icone: '⚙️',
    titre: 'Fichiers, session et affichage',
    sousTitre: 'Limites techniques de l’application.',
    cles: ['TAILLE_MAX_FICHIER', 'DUREE_SESSION_MINUTES'],
  },
  {
    id: 'securite',
    // icone: '🔒',
    titre: 'Sécurité',
    sousTitre: 'Durée de validité des demandes et des mots de passe temporaires (en minutes).',
    cles: ['DUREE_VALIDITE_DEMANDE_RESET', 'DUREE_VALIDITE_MDP_TEMPORAIRE'],
  },
]

/** Libellés lisibles par clé (sans les texte bruts) et unités de mesure. */
const LIBELLES: Record<string, { label: string; unite?: string; aide?: string }> = {
  NOM_APPLICATION: { label: 'Nom de l’application', aide: 'Titre affiché.' },
  DEVISE: { label: 'Devise', aide: 'Code ISO affiché sur les factures et dans l’interface (ex. MGA, EUR, USD).' },
  // URL_APPLICATION: { label: 'URL du frontend', aide: 'Base utilisée pour construire les liens envoyés par courriel.' },

  COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS: {
    label: 'Copie de l’e-mail automatique de paiement',
    aide: 'Seuls les contacts cochés sont mis en copie de l’e-mail envoyé automatiquement après un paiement. Aucune case cochée = aucune copie vers le personnel. Les envois manuels restent indépendants.',
  },

  SIGNATURE_EMAIL: {
    label: 'Signature des e-mails',
    aide: 'HTML ajouté en bas de tous les e-mails envoyés. Laisser vide pour envoyer sans signature. Les liens (téléphone, WhatsApp, e-mail) sont autorisés.',
  },

  JOURS_RETARD_PRESTATION_DEBOURS: {
    label: 'Retard prestation / débours',
    unite: 'jours',
    aide: 'Facture non soldée après X jours → notification « Retard de paiement ».',
  },
  JOURS_RETARD_ABONNEMENT: {
    label: 'Retard abonnement mensuel',
    unite: 'jours',
    aide: 'Facture non soldée après X jours depuis la date d’émission → notification « Retard de paiement ».',
  },
  JOUR_CREATION_FACTURE_MENSUELLE: {
    label: 'Jour de création mensuelle',
    unite: 'jours',
    aide: 'Jour de création facture mensuelle des abonnements.',
  },
  JOURS_RAPPEL_AVANT_CREATION_MENSUELLE: {
    label: 'Rappel avant création mensuelle',
    unite: 'jours',
    aide: 'Rappel du jour de création des factures mensuelle des abonnements.',
  },
  TAUX_TVA: { label: 'Taux TVA', unite: '%', aide: 'Taux appliqué par défaut sur les documents si aucun taux n’est indiqué.' },

  HEURE_SAUVEGARDE_AUTOMATIQUE: { label: 'Heure de la sauvegarde', aide: 'Déclenchement de la sauvegarde automatique quotidienne.' },

  TAILLE_MAX_FICHIER: { label: 'Taille maximale des fichiers', unite: 'octets', aide: 'Taille maximale d’un fichier pièce jointe (≈ 10 Mo par défaut).' },
  DUREE_SESSION_MINUTES: { label: 'Durée de session', unite: 'minutes', aide: 'Durée avant expiration automatique d’une session inactive.' },
  PAGINATION_TAILLE_DEFAUT: { label: 'Taille de page par défaut', unite: 'éléments', aide: 'Nombre de résultats affichés par page dans les listes.' },
  PAGINATION_FACTURATION: { label: 'Pagination de Facturation', unite: 'lignes', aide: 'Nombre de lignes affichées par page dans le tableau de facturation de la fiche client (PAGINATION_FACTURATION).' },

  DUREE_VALIDITE_DEMANDE_RESET: {
    label: 'Validité de la demande de réinitialisation',
    unite: 'minutes',
    aide: 'Durée après laquelle une demande restée sans traitement est expirée automatiquement.',
  },
  DUREE_VALIDITE_MDP_TEMPORAIRE: {
    label: 'Durée de validité du mot de passe temporaire',
    unite: 'minutes',
    aide: 'Durée avant que le mot de passe temporaire attribué ne soit plus valide.',
  },
}

/** Section de type decimal → saisie décimale ; TIME → saisie heure; sinon entier. */
function inputType(champ: ApplicationConfiguration): 'text' | 'number' | 'time' {
  if (champ.typeValeur === 'TIME') return 'time'
  if (champ.typeValeur === 'STRING') return 'text'
  return 'number'
}

/** Identifiants de contacts stockés dans une valeur « 3,7,12 ». */
function idsCoches(valeur: string | undefined): Set<string> {
  return new Set(
    (valeur ?? '')
      .split(',')
      .map((v) => v.trim())
      .filter(Boolean),
  )
}

/** Signature actuelle proposée en modèle à insérer dans l'éditeur. */
const SIGNATURE_MODELE = `<p><strong>RAZAKARIVONY Canisius Didero</strong><br/>
Responsable Traitement Dossier Client<br/>
<span style="color:#2e9e44;"><strong>Cabinet Excellent – CABEX</strong></span><br/>
Lot II P 154 JC Avaradoha, Antananarivo 101</p>
<p><strong>Appel :</strong> <a href="tel:+261386005412">+261 38 60 054 12</a> / <a href="tel:+261344440022">+261 34 44 400 22</a></p>
<p><a href="https://wa.me/261386005412">Cliquez ici pour discussion WhatsApp 038 60 054 12</a></p>
<p><a href="mailto:gestionclient.cabex@gmail.com">gestionclient.cabex@gmail.com</a></p>`

function champNumberStep(champ: ApplicationConfiguration): string | undefined {
  if (champ.typeValeur === 'DECIMAL' || champ.typeValeur === 'NUMERIC') return 'any'
  return '1'
}

function champMin(champ: ApplicationConfiguration): number | undefined {
  return champ.typeValeur === 'DECIMAL' || champ.typeValeur === 'NUMERIC' ? undefined : 0
}

/** Configuration branchée sur l'API : GET /configuration, PUT /configuration/{cle}. */
export function ConfigurationPage() {
  const { data, loading, error, reload } = useApi<ApplicationConfiguration[]>(
    () => configurationApi.list(),
    [],
  )
  const { data: contacts } = useApi<ContactPersonnel[]>(
    () => contactsPersonnelApi.listActifs(),
    [],
  )
  const [valeurs, setValeurs] = useState<Record<string, string>>({})
  const [base, setBase] = useState<Record<string, string> | null>(null)
  const [message, setMessage] = useState<string | null>(null)
  const [erreur, setErreur] = useState<string | null>(null)
  const [enregistrement, setEnregistrement] = useState(false)

  // Initialise le formulaire à la réception des données (une seule fois par chargement).
  const empreinte = (data ?? []).map((c) => `${c.cle}=${c.valeur}`).join('|')
  if (data && base === null) {
    const map: Record<string, string> = {}
    for (const c of data) map[c.cle] = c.valeur
    setBase(map)
    setValeurs(map)
  }

  const sections = useMemo(() => {
    const parCle = new Map((data ?? []).map((c) => [c.cle, c]))
    const rangees = new Set<string>()
    const bloc = SECTIONS.map((s) => ({
      ...s,
      champs: s.cles.flatMap((cle) => {
        const c = parCle.get(cle)
        if (!c) return []
        rangees.add(cle)
        return [c]
      }),
    })).filter((s) => s.champs.length > 0)
    const autres = (data ?? []).filter((c) => !rangees.has(c.cle))
    if (autres.length > 0) {
      bloc.push({
        id: 'autres',
        // icone: '🗂️',
        titre: 'Autres paramètres',
        sousTitre: 'Paramètres supplémentaires présents en base (non classés).',
        cles: [],
        champs: autres,
      })
    }
    return bloc
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [empreinte])

  const diffs = base != null
    ? Object.keys(valeurs).filter((cle) => valeurs[cle] !== base[cle])
    : []
  const modifie = diffs.length > 0

  /** Coche/décoche un contact du personnel pour la copie automatique des e-mails. */
  const basculerContact = (cle: string, id: number) => {
    const coches = idsCoches(valeurs[cle])
    if (coches.has(String(id))) coches.delete(String(id))
    else coches.add(String(id))
    const tri = [...coches].sort((a, b) => Number(a) - Number(b))
    setValeurs((v) => ({ ...v, [cle]: tri.join(',') }))
    setMessage(null)
    setErreur(null)
  }

  const handleAnnuler = () => {
    if (base) setValeurs(base)
    setMessage(null)
    setErreur(null)
  }

  const handleEnregistrer = async () => {
    if (!base) return
    setEnregistrement(true)
    setMessage(null)
    setErreur(null)
    try {
      for (const cle of diffs) {
        await configurationApi.update(cle, valeurs[cle])
      }
      setMessage(
        diffs.length === 0
          ? 'Aucune modification à enregistrer.'
          : `Configuration enregistrée (${diffs.length} paramètre${diffs.length > 1 ? 's' : ''}).`,
      )
      reload()
      setBase(null)
    } catch (err) {
      setErreur(err instanceof Error ? err.message : 'Échec de l’enregistrement')
    } finally {
      setEnregistrement(false)
    }
  }

  if (loading) return <Spinner label="Chargement de la configuration…" />
  if (error || !data) {
    return (
      <div className="app-page">
        <Alert tone="danger">{error ?? 'Impossible de charger la configuration.'}</Alert>
      </div>
    )
  }

  return (
    <div className="app-page administration-page">
      <header className="page-header page-header-sticky">
        <div>
          <h1>Configuration</h1>
          <p>
            Les paramètres directement utilisés par l&apos;application. Chaque paramètre est
            enregistré individuellement&nbsp;.
          </p>
        </div>
        <div className="actions">
          <button type="button" className="btn-ghost" onClick={handleAnnuler} disabled={!modifie}>
            Annuler
          </button>
          <button
            type="button"
            className="btn-primary"
            onClick={() => void handleEnregistrer()}
            disabled={enregistrement || !modifie}
          >
            {enregistrement
              ? 'Enregistrement…'
              : modifie
                ? `Enregistrer (${diffs.length})`
                : 'Enregistrer'}
          </button>
        </div>
      </header>

      {message && (
        <FlashAlert tone="success" onClose={() => setMessage(null)}>
          {message}
        </FlashAlert>
      )}
      {erreur && (
        <FlashAlert tone="danger" onClose={() => setErreur(null)}>
          {erreur}
        </FlashAlert>
      )}

      <div className="config-layout">
        <div className="config-content">
          {sections.map((section) => (
            <section id={section.id} key={section.id} className="card config-card">
              <header className="config-card__head">
                {/* <span className="config-card__icone" aria-hidden="true">{section.icone}</span> */}
                <div className="config-card__titre">
                  <h2>{section.titre}</h2>
                  <p className="section-note">{section.sousTitre}</p>
                </div>
                <span className="config-card__compte">
                  {section.champs.length}<span className="config-card__compte-suffixe">&nbsp;param.</span>
                </span>
              </header>

              <div className="form-grid form-grid--2 config-grille">
                {section.champs.map((champ) => {
                  const meta = LIBELLES[champ.cle]
                  const label = meta?.label ?? champ.description ?? champ.cle
                  const unite = meta?.unite
                  const typeValeur = champ.typeValeur
                  const modifiable = champ.modifiable !== false

                  if (champ.cle === 'COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS') {
                    const coches = idsCoches(valeurs[champ.cle])
                    const contactsActifs = contacts ?? []
                    const idsActifs = new Set(contactsActifs.map((c) => String(c.id)))
                    const inconnus = [...coches].filter((id) => !idsActifs.has(id))
                    return (
                      <div key={champ.cle} className="field config-row config-row--contacts">
                        <div className="config-row__tete">
                          <span className="field-label">{label}</span>
                          {!modifiable && <span className="pill wt">Verrouillé</span>}
                        </div>
                        {contactsActifs.length === 0 ? (
                          <span className="form-help">
                            Aucun contact actif du personnel. Ajoutez-en dans Administration ›
                            Contacts du personnel.
                          </span>
                        ) : (
                          <div className="config-contacts" role="group" aria-label={label}>
                            {contactsActifs.map((contact) => (
                              <label key={contact.id} className="config-contact">
                                <input
                                  type="checkbox"
                                  checked={coches.has(String(contact.id))}
                                  disabled={!modifiable}
                                  onChange={() => basculerContact(champ.cle, contact.id)}
                                />
                                <span className="config-contact__texte">
                                  <span className="config-contact__nom">{contact.nom}</span>
                                  <span className="config-contact__email">{contact.email}</span>
                                  {contact.poste && (
                                    <span className="config-contact__poste">{contact.poste}</span>
                                  )}
                                </span>
                              </label>
                            ))}
                          </div>
                        )}
                        {inconnus.length > 0 && (
                          <span className="form-help">
                            Contact{inconnus.length > 1 ? 's' : ''} {inconnus.join(', ')}{' '}
                            inactive{inconnus.length > 1 ? 's' : ''} ou supprimé
                            {inconnus.length > 1 ? 's' : ''} : ignoré
                            {inconnus.length > 1 ? 's' : ''} à l’envoi.
                          </span>
                        )}
                        {meta?.aide && <span className="form-help">{meta.aide}</span>}
                        <span className="form-help form-help--code">
                          <code className="code-inline">{champ.cle}</code>
                        </span>
                      </div>
                    )
                  }

                  if (champ.cle === 'SIGNATURE_EMAIL') {
                    const valeur = valeurs[champ.cle] ?? ''
                    return (
                      <div key={champ.cle} className="field config-row config-row--signature">
                        <div className="config-row__tete">
                          <span className="field-label">{label}</span>
                          {!modifiable && <span className="pill wt">Verrouillé</span>}
                        </div>
                        <div className="config-signature">
                          <div className="config-signature__edition">
                            <textarea
                              className="config-signature__saisie"
                              rows={10}
                              value={valeur}
                              disabled={!modifiable}
                              placeholder="HTML de la signature — laisser vide pour ne pas ajouter de signature"
                              aria-label={label}
                              onChange={(e) => {
                                setValeurs((v) => ({ ...v, [champ.cle]: e.target.value }))
                                setMessage(null)
                                setErreur(null)
                              }}
                            />
                            {valeur.trim() === '' && modifiable && (
                              <button
                                type="button"
                                className="btn-ghost"
                                onClick={() => {
                                  setValeurs((v) => ({ ...v, [champ.cle]: SIGNATURE_MODELE }))
                                  setMessage(null)
                                  setErreur(null)
                                }}
                              >
                                Insérer le modèle actuel
                              </button>
                            )}
                          </div>
                          <div className="config-signature__apercu">
                            <span className="form-help">Aperçu :</span>
                            {valeur.trim() === '' ? (
                              <span className="form-help">
                                Aucune signature : les e-mails seront envoyés sans signature.
                              </span>
                            ) : (
                              <iframe
                                title="Aperçu de la signature"
                                sandbox=""
                                srcDoc={'<!doctype html><html><head><meta charset="utf-8"/></head>'
                                  + '<body style="margin:8px;font-family:Arial,sans-serif;'
                                  + 'font-size:14px;color:#222;">' + valeur + '</body></html>'}
                              />
                            )}
                          </div>
                        </div>
                        {meta?.aide && <span className="form-help">{meta.aide}</span>}
                        <span className="form-help form-help--code">
                          <code className="code-inline">{champ.cle}</code>
                        </span>
                      </div>
                    )
                  }

                  return (
                    <label key={champ.cle} className="field config-row">
                      <div className="config-row__tete">
                        <span className="field-label">{label}</span>
                        {!modifiable && <span className="pill wt">Verrouillé</span>}
                      </div>
                      <div className="config-row__saisie">
                        <input
                          type={inputType(champ)}
                          step={champNumberStep(champ)}
                          min={champMin(champ)}
                          inputMode={typeValeur !== 'STRING' ? 'numeric' : undefined}
                          value={valeurs[champ.cle] ?? ''}
                          disabled={!modifiable}
                          onChange={(e) => {
                            setValeurs((v) => ({ ...v, [champ.cle]: e.target.value }))
                            setMessage(null)
                            setErreur(null)
                          }}
                          aria-label={label}
                        />
                        {unite && <span className="config-row__unite">{unite}</span>}
                      </div>
                      {meta?.aide && <span className="form-help">{meta.aide}</span>}
                      <span className="form-help form-help--code">
                        <code className="code-inline">{champ.cle}</code>
                        {!modifiable && ' — paramètre système non modifiable depuis l’interface'}
                      </span>
                    </label>
                  )
                })}
              </div>

              {/* {section.id === 'alertes' && (
                <div className="config-apercu">
                  <span className="config-apercu__icone" aria-hidden="true">💡</span>
                  <p>
                    <strong>Aperçu des notifications associées.</strong>
                    {' '}Une facture non soldée déclenche un <em>rappel de retard</em> au-delà de
                    <strong> {valeurs.JOURS_RETARD_PRESTATION_DEBOURS ?? 5} jours</strong> pour
                    les prestations/débours (validation de la facture) et de
                    <strong> {valeurs.JOURS_RETARD_ABONNEMENT ?? 7} jours</strong> pour l’abonnement
                    mensuel (date d’émission de la facture).
                    {' '}La facture mensuelle propose également un rappel
                    <strong> {valeurs.JOURS_RAPPEL_AVANT_CREATION_MENSUELLE ?? 5} jours avant</strong>
                    {' '}et le jour J (<strong>le {valeurs.JOUR_CREATION_FACTURE_MENSUELLE ?? 15} du mois</strong>).
                    {' '}Ces valeurs ne sont que des rappels ; la création de la facture reste possible à n’importe quelle date.
                  </p>
                </div>
              )} */}
            </section>
          ))}
        </div>
      </div>
    </div>
  )
}
