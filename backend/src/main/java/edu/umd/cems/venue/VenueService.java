package edu.umd.cems.venue;

import edu.umd.cems.db.OrganizerPostgres;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@ConditionalOnProperty(name = "cems.events.enabled", havingValue = "true")
class VenueService {
    private final OrganizerPostgres database;

    VenueService(OrganizerPostgres database) {
        this.database = database;
    }

    List<VenueOption> organizerOptions(int viewer, String sessionHash) {
        return database.jdbc().query("select id, name, capacity from cems_venue.organizer_options(?, ?)",
                (row, index) -> new VenueOption(row.getInt("id"), row.getString("name"), row.getInt("capacity")),
                viewer, sessionHash);
    }

    record VenueOption(int id, String name, int capacity) {}
}
