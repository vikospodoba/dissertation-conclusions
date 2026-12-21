package ru.mirea.dissertation.meeting;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.meeting.domain.Ballot;
class BallotTest {
    @Test void roundsThresholdUpAndCountsInvalidBallotsInAttendance() {
        var r=Ballot.evaluate(7,5,4,0,1,2,3,2,3);assertThat(r.requiredPresent()).isEqualTo(5);assertThat(r.requiredFor()).isEqualTo(4);assertThat(r.status()).isEqualTo("POSITIVE");
        assertThat(Ballot.evaluate(7,5,3,1,1,2,3,2,3).status()).isEqualTo("NEGATIVE");
        assertThat(Ballot.evaluate(7,5,4,1,1,2,3,2,3).status()).isEqualTo("INVALID");
    }
    @Test void checksQuorumAndRejectsInvalidFractions() {
        assertThat(Ballot.evaluate(7,4,null,null,null,2,3,2,3).status()).isEqualTo("NO_QUORUM");
        assertThatThrownBy(()->Ballot.evaluate(7,7,5,2,0,2,0,2,3)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void thresholdBoundariesMissingValuesAndUnanimity() {
        assertThat(Ballot.evaluate(1,1,1,0,0,2,3,2,3).status()).isEqualTo("POSITIVE");
        assertThat(Ballot.evaluate(3,2,1,1,0,2,3,2,3).status()).isEqualTo("NEGATIVE");
        assertThat(Ballot.evaluate(3,2,2,0,0,2,3,2,3).status()).isEqualTo("POSITIVE");
        assertThat(Ballot.evaluate(0,0,0,0,0,2,3,2,3).status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(Ballot.evaluate(3,3,2,null,0,2,3,2,3).status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(Ballot.evaluate(3,3,-1,4,0,2,3,2,3).status()).isEqualTo("INVALID");
        assertThat(Ballot.evaluate(3,3,2,0,0,2,3,2,3).status()).isEqualTo("INVALID");
        assertThat(Ballot.evaluate(1000,1000,999,1,0,1,1,1,1).status()).isEqualTo("NEGATIVE");
        assertThat(Ballot.evaluate(1000,1000,1000,0,0,1,1,1,1).status()).isEqualTo("POSITIVE");
        assertThatThrownBy(()->Ballot.evaluate(3,4,3,1,0,2,3,2,3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->Ballot.evaluate(3,3,2,1,0,0,3,2,3)).isInstanceOf(IllegalArgumentException.class);
    }
}
