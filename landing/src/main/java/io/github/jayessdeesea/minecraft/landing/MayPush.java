package io.github.jayessdeesea.minecraft.landing;

import java.util.List;
import java.util.Optional;

/**
 * The pre-push hook's question of the journal (backlog/landing-batches.md, "Pure decisions"); the lock is the shell's
 * half. A batch lands whole, as one push of its last member onto its base (recommendation 2), so the push may go only
 * when the journal's last n records are the {@code Verified}s of its header's n members, in order - member 1 on the
 * base, each other on the one before - pushing member n's candidate on the base. What stands before them does not
 * matter, so a land cut short by a crash and begun again with nothing written between is pushed; a prefix, a broken
 * chain or any other record last is not. A {@code Verified} in no batch last is an entry alone: its candidate on its
 * parent, as before batches.
 */
public final class MayPush {

    private MayPush() {
    }

    public static boolean allows(List<JournalRecord> journal, Sha sha, Sha remoteSha) {
        if (journal.isEmpty() || !(journal.getLast() instanceof JournalRecord.Verified last)) {
            return false;
        }
        if (last.batch() == null) {
            return last.candidate().equals(sha) && last.parent().equals(remoteSha);
        }
        Optional<JournalRecord.Batch> header = journal.stream()
                .filter(r -> r instanceof JournalRecord.Batch b && b.batch().equals(last.batch()))
                .map(JournalRecord.Batch.class::cast).findFirst();
        if (header.isEmpty() || journal.size() < header.get().members().size()) {
            return false;
        }
        List<Member> members = header.get().members();
        List<JournalRecord> tail = journal.subList(journal.size() - members.size(), journal.size());
        Sha below = header.get().base();
        for (int k = 0; k < members.size(); k++) {
            Member m = members.get(k);
            if (!(tail.get(k) instanceof JournalRecord.Verified v) || !last.batch().equals(v.batch())
                    || !v.id().equals(m.id()) || !v.candidate().equals(m.candidate()) || !v.parent().equals(below)) {
                return false;
            }
            below = v.candidate();
        }
        return sha.equals(last.candidate()) && remoteSha.equals(header.get().base());
    }
}
