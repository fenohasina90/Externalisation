/**
 * Nettoie et normalise le HTML de description (éditeur WYSIWYG des services).
 * Aucune dépendance externe : on parcourt le DOM analysé et on ne conserve
 * qu'une liste fermée de balises et de propriétés CSS.
 */
const BALISES_AUTORISEES = new Set([
  'P', 'DIV', 'BR', 'STRONG', 'B', 'EM', 'I', 'U', 'S', 'UL', 'OL', 'LI', 'FONT', 'SPAN',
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

/** Propriétés CSS de mise en forme autorisées sur un <span>. */
function regleCssAutorisee(regle: string): boolean {
  if (/^font-weight\s*:\s*(bold|[6-9]00)$/.test(regle)) return true
  if (/^font-style\s*:\s*(italic|oblique)$/.test(regle)) return true
  if (/^(text-decoration|text-decoration-line)\s*:\s*underline/.test(regle)) return true
  const police = /^font-family\s*:\s*(.+)$/.exec(regle)
  if (police) {
    const famille = police[1].split(',')[0].replace(/["']/g, '').trim()
    return POLICES_DESCRIPTION.includes(famille)
  }
  return false
}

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
      if (element.tagName === 'FONT' && attribut.name === 'face'
        && POLICES_DESCRIPTION.includes(attribut.value)) {
        continue
      }
      if (element.tagName === 'SPAN' && attribut.name === 'style') {
        const regles = (attribut.value.split(';')
          .map((regle) => regle.trim().toLowerCase())
          .filter(regleCssAutorisee))
        if (regles.length) element.setAttribute('style', regles.join('; '))
        else element.removeAttribute('style')
        continue
      }
      element.removeAttribute(attribut.name)
    }
  }

  return document.body.innerHTML
}

/**
 * Convertit les <span style="..."> produits par les navigateurs en balises
 * sémantiques (<strong>, <em>, <u>, <font face>), puis nettoie le résultat.
 * C'est cette version qui est enregistrée, afin que le rendu soit identique
 * dans l'éditeur et dans la consultation du service.
 */
export function normaliserHtmlDescription(html: string): string {
  const document = new DOMParser().parseFromString(html, 'text/html')
  const spans = Array.from(document.body.querySelectorAll('span')).reverse()

  for (const span of spans) {
    const parent = span.parentNode
    if (!parent) continue
    const suivant = span.nextSibling
    const enfants = Array.from(span.childNodes)
    const style = span.style
    const famille = style.fontFamily.split(',')[0].replace(/["']/g, '').trim()
    const gras = style.fontWeight === 'bold' || Number(style.fontWeight) >= 600
    const italique = style.fontStyle === 'italic' || style.fontStyle === 'oblique'
    const souligne = (style.textDecoration ?? '').toLowerCase().includes('underline')
      || (style.textDecorationLine ?? '').toLowerCase().includes('underline')

    span.remove()
    let racine: Element | null = null
    let courant: Element | null = null
    const envelopper = (balise: string, attribut?: [string, string]) => {
      const element = document.createElement(balise)
      if (attribut) element.setAttribute(attribut[0], attribut[1])
      if (courant) courant.appendChild(element)
      else racine = element
      courant = element
    }

    if (POLICES_DESCRIPTION.includes(famille)) envelopper('font', ['face', famille])
    if (souligne) envelopper('u')
    if (italique) envelopper('em')
    if (gras) envelopper('strong')
    for (const enfant of enfants) {
      const cible = courant as Element | null
      if (cible) cible.appendChild(enfant)
      else parent.insertBefore(enfant, suivant)
    }
    const debut = racine as Element | null
    if (debut) parent.insertBefore(debut, suivant)
  }

  return nettoyerHtmlDescription(document.body.innerHTML)
}

/** Texte nu (pour un aperçu compact ou un export), sans balises. */
export function descriptionEnTexte(html: string | null | undefined): string {
  if (!html) return ''
  const document = new DOMParser().parseFromString(html, 'text/html')
  return (document.body.textContent ?? '').replace(/\s+/g, ' ').trim()
}
