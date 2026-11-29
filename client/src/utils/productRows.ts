import type { Conversion } from '../schemas/conversion.ts'

/** One line of the ProductRows editor, as typed. The key only identifies the row for React. */
export type ProductRow = { key: number; productId: string; howSoldId: string; quantity: string }

export type ProductRowErrors = Partial<Record<'productId' | 'quantity', string>>

/** A filled-in row, ready to send. */
export type ProductItem = { key: number; productId: string; howSoldId: string | null; quantity: number }

const MAX_QUANTITY = 1_000_000
let lastKey = 0

export const newProductRow = (): ProductRow => ({ key: ++lastKey, productId: '', howSoldId: '', quantity: '1' })

/** A row nobody has touched: ignored on save, so a spare empty row is harmless. */
export const isBlankRow = (row: ProductRow) => !row.productId && !row.howSoldId && row.quantity === '1'

const wholeQuantity = (text: string) => {
  const quantity = Number(text)
  return /^\d+$/.test(text.trim()) && quantity >= 1 && quantity <= MAX_QUANTITY ? quantity : null
}

/**
 * Checks every filled-in row. If all rows are untouched, the first one reports what is missing.
 *
 * @param productProblem why a chosen product cannot be used (e.g. the supplier does not supply it), or null
 */
export function checkProductRows(
  rows: ProductRow[],
  productProblem: (productId: string) => string | null = () => null,
): { items: ProductItem[]; errors: Record<number, ProductRowErrors> } {
  let filled = rows.filter((r) => !isBlankRow(r))
  if (filled.length === 0) filled = rows.slice(0, 1)

  const items: ProductItem[] = []
  const errors: Record<number, ProductRowErrors> = {}
  for (const row of filled) {
    const quantity = wholeQuantity(row.quantity)
    const productId = row.productId ? productProblem(row.productId) : 'Product is required'
    if (productId || quantity === null) {
      errors[row.key] = {
        productId: productId ?? undefined,
        quantity: quantity === null ? 'Enter a whole number from 1 to 1,000,000' : undefined,
      }
    } else {
      items.push({ key: row.key, productId: row.productId, howSoldId: row.howSoldId || null, quantity })
    }
  }
  return { items, errors }
}

/**
 * How many base units one of `unitId` is for a product, following conversions down the hierarchy. A product's own
 * conversion wins over a general one, as on the server. No unit means base units.
 */
export function baseFactor(conversions: Conversion[], productId: string, unitId: string): number {
  let factor = 1
  let unit = unitId
  const seen = new Set<string>()
  while (unit && !seen.has(unit)) {
    seen.add(unit)
    const from = conversions.filter((c) => c.parentHowSoldId === unit)
    const step = from.find((c) => c.productId === productId) ?? from.find((c) => c.productId === null)
    if (!step) break
    factor *= step.unitConversion
    unit = step.childHowSoldId
  }
  return factor
}

/**
 * What a row is worth at the product's base price: its quantity in whole base units times that price. Null while the
 * row has no product or no valid quantity.
 */
export function rowAmount(
  row: ProductRow,
  basePrice: number | undefined,
  conversions: Conversion[],
): { baseUnits: number; amount: number } | null {
  const quantity = wholeQuantity(row.quantity)
  if (basePrice === undefined || quantity === null) return null
  // The tiny addition keeps 0.1 x 30 from rounding down to 2.
  const baseUnits = Math.floor(quantity * baseFactor(conversions, row.productId, row.howSoldId) + 1e-9)
  return { baseUnits, amount: Math.round(baseUnits * basePrice * 100) / 100 }
}
