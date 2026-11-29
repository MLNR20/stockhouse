import { z } from 'zod'
import { timestampFields } from './timestamps.ts'

/**
 * A unit of measure is the backend's "how sold" unit (Each, Pack, Case, Pallet...):
 * GET /api/how-sold. Conversions between units live at /api/how-sold-conversions.
 */
export const unitOfMeasureSchema = z.object({
  id: z.string(),
  name: z.string(),
  /** Place in the hierarchy: 1 is the highest unit (e.g. Pallet), 5 the lowest (e.g. Each). */
  level: z.number(),
  ...timestampFields,
})

export type UnitOfMeasure = z.infer<typeof unitOfMeasureSchema>

export const UNIT_LEVELS = ['1', '2', '3', '4', '5'] as const

/** Form validation: the limits mirror the backend (100 characters, level 1 to 5). */
export const unitOfMeasureInputSchema = z.object({
  name: z.string().trim().min(1, 'Name is required').max(100, 'Name must be 100 characters or fewer'),
  level: z.string().regex(/^[1-5]$/, 'Choose a level from 1 to 5').transform(Number),
})

export type UnitOfMeasureFormValues = z.input<typeof unitOfMeasureInputSchema>
export type UnitOfMeasureInput = z.output<typeof unitOfMeasureInputSchema>
