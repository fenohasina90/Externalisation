/**
 * Nettoie un HTML de description (éditeur WYSIWYG des services) avant tout
 * rendu. Aucune dépendance externe : on parcourt le DOM analysé et on ne
 * conserve qu'une liste fermée de balises et d'attributs.
 */
const BALISES_AUTORISEES = new Set([
  'P', 'DIV', 'BR', 'STRONG', 'B', 'EM', 'I', 'U', 'S', 'UL', 'OL', 'LI', 'FONT',
])

/** Balises dont le contenu ne doit jamais être réinjecté. */
const BALISES_SUPPRIMEES = new Set([
  'SCRIPT', 'STYLE', 'IFRAME', 'OBJECT', 'EMBED', 'SVG', 'MATH', 'LINK', 'META',
])

/** Polices proposées dans la barre d'outils. */
export const POLICES_DESCRIPTION = [
  'Arial',
  'Times New Roman',
  'Georgia',
  'Courier New',
  'Verdana',
  'Tahoma',
  'Impact',
]

export function nettoyerHtmlDescription(html: string | null | undefined): string {
  if (!html) return ''
  const document = new DOMParser().parseFromString(html, 'text/html')

  // Traitement du plus profond vers la racine : les enfants déjà nettoyés
  // restent valides lorsque leur parent est déroulé.
  const elements = Array.from(document.body.querySelectorAll('*')).reverse()
  for (const element of elements) {
    if (BALISES_SUPPRIMEES.has(element.tagName)) {
      element.remove()
      continue
    }
    if (!BALISES_AUTORISEES.has(element.tagName)) {
      const parent = element.parentNode
      if (parent) {
        while (element.firstChild) parent.insertBefore(element.firstChild, element)
        element.remove()
      }
      continue
    }
    for (const attribut of Array.from(element.attributes)) {
      const autorise = element.tagName === 'FONT'
        && attribut.name === 'face'
        && POLICES_DESCRIPTION.includes(attribut.value)
      if (!autorise) element.removeAttribute(attribut.name)
    }
  }

  return document.body.innerHTML
}

/** Texte nu (pour un aperçu compact ou un export), sans balises. */
export function descriptionEnTexte(html: string | null | undefined): string {
  if (!html) return ''
  const document = new DOMParser().parseFromString(html, 'text/html')
  return (document.body.textContent ?? '').replace(/\s+/g, ' ').trim()
}
