import { buildQuery, http } from '@/api/http'
import type { ApiPage, PageQuery } from '@/types'
import type { Role, Utilisateur } from '@/features/auth/types'
import type {
  ApplicationConfiguration,
  AuditEntry,
  CibleReinitialisation,
  ContactPersonnel,
  CreateContactPersonnelPayload,
  CreateModePaiementPayload,
  CreateRolePayload,
  CreateStatutPayload,
  CreateUtilisateurPayload,
  DemandeReinitialisation,
  ModePaiementAdmin,
  Permission,
  ReinitialisationResponse,
  RoleDetail,
  StatutDemandeConfig,
  StatutDemandeReinitialisation,
  UpdateRolePayload,
} from '../types'

export interface UtilisateursFiltres {
  roleId?: number
  actif?: boolean
}

export const utilisateursApi = {
  async list(
    page: PageQuery,
    filters: UtilisateursFiltres = {},
    search?: string | null,
  ): Promise<ApiPage<Utilisateur>> {
    const { data } = await http.get<ApiPage<Utilisateur>>('/utilisateurs', {
      params: buildQuery(
        { search: search ?? undefined, roleId: filters.roleId, actif: filters.actif },
        page,
      ),
    })
    return data
  },

  async get(id: number): Promise<Utilisateur> {
    const { data } = await http.get<Utilisateur>(`/utilisateurs/${id}`)
    return data
  },

  async create(payload: CreateUtilisateurPayload): Promise<Utilisateur> {
    const { data } = await http.post<Utilisateur>('/utilisateurs', payload)
    return data
  },

  async update(id: number, payload: CreateUtilisateurPayload): Promise<Utilisateur> {
    const { data } = await http.put<Utilisateur>(`/utilisateurs/${id}`, payload)
    return data
  },

  async toggleActivation(id: number, actif: boolean): Promise<Utilisateur> {
    const { data } = await http.patch<Utilisateur>(`/utilisateurs/${id}/activation`, { actif })
    return data
  },

  async remove(id: number): Promise<void> {
    await http.delete(`/utilisateurs/${id}`)
  },
}

export const rolesApi = {
  async list(): Promise<Role[]> {
    const { data } = await http.get<Role[]>('/roles')
    return data
  },

  async get(id: number): Promise<RoleDetail> {
    const { data } = await http.get<RoleDetail>(`/roles/${id}`)
    return data
  },

  async create(payload: CreateRolePayload): Promise<RoleDetail> {
    const { data } = await http.post<RoleDetail>('/roles', payload)
    return data
  },

  async update(id: number, payload: UpdateRolePayload): Promise<RoleDetail> {
    const { data } = await http.put<RoleDetail>(`/roles/${id}`, payload)
    return data
  },
}

export const statutsApi = {
  async list(
    page: PageQuery,
    filters: { actif?: boolean } = {},
  ): Promise<ApiPage<StatutDemandeConfig>> {
    const { data } = await http.get<ApiPage<StatutDemandeConfig>>('/statuts', {
      params: buildQuery({ actif: filters.actif, sort: 'ordre,asc' }, page),
    })
    return data
  },

  async create(payload: CreateStatutPayload): Promise<StatutDemandeConfig> {
    const { data } = await http.post<StatutDemandeConfig>('/statuts', payload)
    return data
  },

  async update(id: number, payload: CreateStatutPayload): Promise<StatutDemandeConfig> {
    const { data } = await http.put<StatutDemandeConfig>(`/statuts/${id}`, payload)
    return data
  },

  async setActif(id: number, actif: boolean): Promise<StatutDemandeConfig> {
    const { data } = await http.patch<StatutDemandeConfig>(`/statuts/${id}/activation`, { actif })
    return data
  },
}

export const modesPaiementApi = {
  async list(
    page: PageQuery,
    filters: { actif?: boolean } = {},
  ): Promise<ApiPage<ModePaiementAdmin>> {
    const { data } = await http.get<ApiPage<ModePaiementAdmin>>('/modes-paiement', {
      params: buildQuery({ actif: filters.actif, sort: 'code,asc' }, page),
    })
    return data
  },

  async create(payload: CreateModePaiementPayload): Promise<ModePaiementAdmin> {
    const { data } = await http.post<ModePaiementAdmin>('/modes-paiement', payload)
    return data
  },

  async update(id: number, payload: CreateModePaiementPayload): Promise<ModePaiementAdmin> {
    const { data } = await http.put<ModePaiementAdmin>(`/modes-paiement/${id}`, payload)
    return data
  },

  async setActif(id: number, actif: boolean): Promise<ModePaiementAdmin> {
    const { data } = await http.patch<ModePaiementAdmin>(`/modes-paiement/${id}/activation`, {
      actif,
    })
    return data
  },
}

export const contactsPersonnelApi = {
  async list(
    page: PageQuery,
    filters: { actif?: boolean; recherche?: string | null } = {},
  ): Promise<ApiPage<ContactPersonnel>> {
    const { data } = await http.get<ApiPage<ContactPersonnel>>('/contacts-personnel', {
      params: buildQuery(
        { actif: filters.actif, recherche: filters.recherche, sort: 'nom,asc' },
        page,
      ),
    })
    return data
  },

  /** Contacts actifs, utilisés pour la sélection des copies d'e-mail. */
  async listActifs(): Promise<ContactPersonnel[]> {
    const { data } = await http.get<ContactPersonnel[]>('/contacts-personnel/actifs')
    return data
  },

  async create(payload: CreateContactPersonnelPayload): Promise<ContactPersonnel> {
    const { data } = await http.post<ContactPersonnel>('/contacts-personnel', payload)
    return data
  },

  async update(id: number, payload: CreateContactPersonnelPayload): Promise<ContactPersonnel> {
    const { data } = await http.put<ContactPersonnel>(`/contacts-personnel/${id}`, payload)
    return data
  },

  async setActif(id: number, actif: boolean): Promise<ContactPersonnel> {
    const { data } = await http.patch<ContactPersonnel>(`/contacts-personnel/${id}/activation`, {
      actif,
    })
    return data
  },

  async remove(id: number): Promise<void> {
    await http.delete(`/contacts-personnel/${id}`)
  },
}

export const permissionsApi = {
  async list(): Promise<Permission[]> {
    const { data } = await http.get<Permission[]>('/permissions')
    return data
  },
}

export interface AuditFiltres {
  utilisateurId?: number | null
  action?: string | null
  module?: string | null
  entite?: string | null
  dateDebut?: string | null
  dateFin?: string | null
}

export const auditApi = {
  async list(page: PageQuery, filters: AuditFiltres = {}): Promise<ApiPage<AuditEntry>> {
    const { data } = await http.get<ApiPage<AuditEntry>>('/audit', {
      params: buildQuery(
        {
          utilisateurId: filters.utilisateurId,
          action: filters.action,
          module: filters.module,
          entite: filters.entite,
          dateDebut: filters.dateDebut,
          dateFin: filters.dateFin,
        },
        page,
      ),
    })
    return data
  },

  async get(id: number): Promise<AuditEntry> {
    const { data } = await http.get<AuditEntry>(`/audit/${id}`)
    return data
  },
}

export interface ConfigurationPublique {
  nomApplication: string
  devise: string
  taillePagination: number
  taillePaginationFacturation: number
}

export const configurationApi = {
  async publique(): Promise<ConfigurationPublique> {
    const { data } = await http.get<ConfigurationPublique>('/configuration/publique')
    return data
  },

  async list(): Promise<ApplicationConfiguration[]> {
    const { data } = await http.get<ApplicationConfiguration[]>('/configuration')
    return data
  },

  async update(cle: string, valeur: string): Promise<ApplicationConfiguration> {
    const { data } = await http.put<ApplicationConfiguration>(`/configuration/${cle}`, {
      valeur,
    })
    return data
  },
}

export const reinitialisationsApi = {
  async list(
    statut: StatutDemandeReinitialisation | null,
    page?: PageQuery,
  ): Promise<ApiPage<DemandeReinitialisation>> {
    const { data } = await http.get<ApiPage<DemandeReinitialisation>>('/password-resets', {
      params: buildQuery({ statut }, page),
    })
    return data
  },

  async get(id: number): Promise<DemandeReinitialisation> {
    const { data } = await http.get<DemandeReinitialisation>(`/password-resets/${id}`)
    return data
  },
}
/** Suppression définitive de données métier sélectionnées (permission REINITIALISER_DONNEES). */
export const reinitialisationDonneesApi = {
  async executer(
    cibles: CibleReinitialisation[],
  ): Promise<ReinitialisationResponse> {
    const { data } = await http.post<ReinitialisationResponse>(
      '/admin/reinitialisation',
      { cibles, confirmation: 'SUPPRIMER' },
    )
    return data
  },
}
