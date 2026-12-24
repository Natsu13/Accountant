// Porovnání šablony souboru se schématem úřadu (XSD): co přibylo a co zmizelo.
export interface SchemaColumn { element: string; column: string; required: boolean; doc: string }

const XS = 'http://www.w3.org/2001/XMLSchema'
const kids = (e: Element, name: string) => [...e.children].filter((c) => c.namespaceURI === XS && c.localName === name)

/** Prvky ze schématu s jejich kolonkami (atributy); prvky bez atributů mají kolonku ''. */
export function readSchema(doc: Document): SchemaColumn[] {
  if (doc.documentElement?.namespaceURI !== XS || doc.documentElement.localName !== 'schema') throw new Error('Tohle není schéma XSD.')
  const types = new Map([...doc.getElementsByTagNameNS(XS, 'complexType')].filter((t) => t.hasAttribute('name')).map((t) => [t.getAttribute('name')!, t]))
  const text = (e: Element) => (kids(e, 'annotation')[0]?.textContent ?? '').replace(/\s+/g, ' ').trim()
  const attrs = (t: Element | undefined): Element[] => !t ? [] : [...kids(t, 'attribute'),
    ...['simpleContent', 'complexContent'].flatMap((c) => kids(t, c)).flatMap((c) => [...kids(c, 'extension'), ...kids(c, 'restriction')]).flatMap((x) => [...attrs(x), ...attrs(types.get((x.getAttribute('base') ?? '').replace(/^.*:/, '')))])]
  const out = new Map<string, SchemaColumn>()
  for (const e of doc.getElementsByTagNameNS(XS, 'element')) {
    const element = e.getAttribute('name')
    if (!element) continue
    const type = kids(e, 'complexType')[0] ?? types.get((e.getAttribute('type') ?? '').replace(/^.*:/, ''))
    const list = attrs(type).filter((a) => a.getAttribute('name') && a.getAttribute('use') !== 'prohibited')
    if (!out.has(element + '/')) out.set(element + '/', { element, column: '', required: false, doc: text(e) })
    for (const a of list) out.set(`${element}/${a.getAttribute('name')}`, { element, column: a.getAttribute('name')!, required: a.getAttribute('use') === 'required', doc: text(a) })
  }
  return [...out.values()]
}

export interface SchemaDiff { unknown: string[]; missing: SchemaColumn[]; unused: SchemaColumn[] }

/** [columns] = prvky šablony a jejich kolonky. unknown = úřad nezná, missing = povinné a chybí, unused = nepovinné, které šablona nevyplňuje. */
export function compareSchema(columns: Record<string, string[]>, schema: SchemaColumn[]): SchemaDiff {
  const known = new Set(schema.map((s) => `${s.element}/${s.column}`))
  const unknown = Object.entries(columns).flatMap(([e, cols]) => !known.has(e + '/') ? [`<${e}>`] : cols.filter((c) => !/^xml/.test(c) && !known.has(`${e}/${c}`)).map((c) => `<${e}> ${c}`))
  const rest = schema.filter((s) => s.column ? columns[s.element] && !columns[s.element].includes(s.column) : !columns[s.element])
  return { unknown, missing: rest.filter((s) => s.required), unused: rest.filter((s) => !s.required) }
}
