package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.world.brain.GroupRecord;
import java.util.List;
import javax.annotation.Nullable;

/**
 * Who takes part: the member entity ids (in act order), the group record built for the event (kept only while it runs; null
 * when the kind has no group), and one line for each candidate left out and why (for the dry run).
 */
public record EventCast(List<Integer> members, @Nullable GroupRecord group, List<String> notes) {
    public boolean isEmpty() {
        return members.isEmpty();
    }
}
