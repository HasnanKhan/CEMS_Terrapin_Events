import { currentSessionHash } from '../auth.js'
import { springEventsEnabled, springVenueOptions } from '../spring-events.js'
import { findVenueCapacity, listVenues } from './repository.js'

export const venues = listVenues
export async function organizerVenueOptions(user) {
  if (!springEventsEnabled()) return listVenues()
  const digest = await currentSessionHash()
  return digest ? springVenueOptions(user.id, digest) : { rows: [], rowCount: 0 }
}
export const capacityFitsVenue = async (db, id, capacity) => capacity <= (await findVenueCapacity(db, id) ?? 0)
