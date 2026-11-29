import { z } from 'zod'
import { timestampFields } from './timestamps.ts'

/** A whole number from 0 to 1,000,000, typed into a form as text. */
const wholeNumber = (label: string) =>
  z
    .string()
    .trim()
    .min(1, `${label} is required`)
    .regex(/^\d+$/, `${label} must be a whole number`)
    .transform(Number)
    .pipe(z.number().int().min(0, `${label} cannot be negative`).max(1_000_000, `${label} cannot exceed 1,000,000`))

/** GET /api/inventory: stock of one product. */
export const inventorySchema = z.object({
  id: z.string(),
  productId: z.string(),
  productName: z.string(),
  /** False when the product was deleted; it is still named. */
  productActive: z.boolean(),
  status: z.string(),
  /** Quantity available to sell, in the base unit. */
  baseQuantity: z.number(),
  /** Returned goods waiting to be resent or released; not available. */
  heldQuantity: z.number(),
  /** At or below this much is a warning; half of it or less is danger. */
  minimumThreshold: z.number(),
  /** True when baseQuantity is at or below minimumThreshold. */
  belowMinimum: z.boolean(),
  /** The unit it is sold in (a "how sold" unit), or null when not set. */
  howSoldId: z.string().nullable(),
  howSoldName: z.string().nullable(),
  /** False when that unit was deleted; it is still named. */
  howSoldActive: z.boolean(),
  ...timestampFields,
})

export type Inventory = z.infer<typeof inventorySchema>

/** One line of a record's stock history: GET /api/inventory/{id}/movements. */
export const movementSchema = z.object({
  id: z.string(),
  type: z.string(),
  availableChange: z.number(),
  heldChange: z.number(),
  availableAfter: z.number(),
  heldAfter: z.number(),
  orderId: z.string().nullable(),
  reorderId: z.string().nullable(),
  performedByName: z.string(),
  createdAt: z.string(),
})

export type Movement = z.infer<typeof movementSchema>

export const MOVEMENT_LABELS: Record<string, string> = {
  OPENING: 'Record created',
  ADJUSTMENT: 'Corrected by hand',
  ORDER_SHIPPED: 'Order shipped',
  ORDER_CANCELLED: 'Shipped order cancelled',
  ORDER_RETURNED: 'Order returned, put on hold',
  ORDER_RESENT: 'Held goods resent',
  HOLD_RELEASED: 'Held goods released',
  REORDER_RECEIVED: 'Reorder received',
}

/** The level is worked out by the server, so the form does not ask for it. */
export const inventoryInputSchema = z.object({
  productId: z.string().min(1, 'Product is required'),
  discontinued: z
    .string()
    .min(1, 'Choose yes or no')
    .transform((value) => value === 'yes'),
  baseQuantity: wholeNumber('Base quantity'),
  minimumThreshold: wholeNumber('Minimum threshold'),
  howSoldId: z.string().transform((value) => (value === '' ? null : value)),
})

export type InventoryFormValues = z.input<typeof inventoryInputSchema>
export type InventoryInput = z.output<typeof inventoryInputSchema>
