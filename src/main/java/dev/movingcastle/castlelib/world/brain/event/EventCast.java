package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.world.brain.GroupRecord;
import java.util.List;
import javax.annotation.Nullable;

/**
 * Who takes part: the member entity ids (in act order), the group record built for the event (kept only while it runs; null
 * when the kind has no group), and one line for each candidate left out and why (for the dry run). lq-311 p2a4: the note lines are
 * built on the first {@link #notes()} call, from the {@link NoteKeeper}'s ids, types and reasons, so a cast nobody reads the notes of
 * builds no strings.
 */
public final class EventCast {
    private final List<Integer> members;
    @Nullable
    private final GroupRecord group;
    private List<String> notes;
    private NoteKeeper keeper;

    public EventCast(List<Integer> members, @Nullable GroupRecord group, List<String> notes) {
        this.members = members;
        this.group = group;
        this.notes = notes;
    }

    EventCast(List<Integer> members, @Nullable GroupRecord group, NoteKeeper keeper) {
        this.members = members;
        this.group = group;
        this.keeper = keeper;
    }

    public List<Integer> members() {
        return members;
    }

    @Nullable
    public GroupRecord group() {
        return group;
    }

    public List<String> notes() {
        if (notes == null) {
            notes = keeper.texts();
            keeper = null;
        }
        return notes;
    }

    public boolean isEmpty() {
        return members.isEmpty();
    }
}
