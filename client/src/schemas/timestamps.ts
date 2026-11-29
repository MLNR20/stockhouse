import { z } from 'zod'

/** Every record from the API carries these (BaseEntity); spread into an entity schema with `...timestampFields`. */
export const timestampFields = {
  /** How many times the record has changed; sent back when saving it (see ifVersion in api.ts). */
  version: z.number(),
  createdAt: z.string(),
  /** Null until the record is first edited. */
  updatedAt: z.string().nullable(),
}
