package dev.flakelab.polluter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PolluterSearchTest {

  private final List<List<String>> probes = new ArrayList<>();

  @Test
  void findsTheOnePolluterAmongMany() {
    List<String> candidates = tests(16);

    SearchResult result =
        new PolluterSearch(20).find(candidates, recording(ran -> ran.contains("t11")));

    assertThat(result).isEqualTo(new SearchResult.Found("t11", probes.size()));
    assertThat(probes.size()).isLessThanOrEqualTo(1 + 2 * 4);
  }

  @Test
  void keepsTheOriginalOrderInEveryProbe() {
    List<String> candidates = List.of("d", "a", "c", "b");

    new PolluterSearch(20).find(candidates, recording(ran -> ran.contains("c")));

    for (List<String> probe : probes) {
      assertThat(candidates).containsSubsequence(probe);
    }
  }

  @Test
  void singleCandidateIsConfirmedWithOneRun() {
    SearchResult result = new PolluterSearch(20).find(List.of("only"), recording(ran -> true));

    assertThat(result).isEqualTo(new SearchResult.Found("only", 1));
  }

  @Test
  void victimThatNeedsTwoTestsHasNoSinglePolluter() {
    Predicate<List<String>> needsBoth = ran -> ran.contains("t1") && ran.contains("t6");

    SearchResult result = new PolluterSearch(20).find(tests(8), recording(needsBoth));

    assertThat(result).isInstanceOf(SearchResult.NoSinglePolluter.class);
    assertThat(((SearchResult.NoSinglePolluter) result).failingTogether()).contains("t1", "t6");
  }

  @Test
  void orderThatNoLongerFailsIsNotReplayed() {
    SearchResult result = new PolluterSearch(20).find(tests(8), recording(ran -> false));

    assertThat(result).isEqualTo(new SearchResult.NotReplayed(1));
  }

  @Test
  void nothingRanBeforeTheVictim() {
    SearchResult result = new PolluterSearch(20).find(List.of(), recording(ran -> true));

    assertThat(result).isEqualTo(new SearchResult.NotReplayed(0));
    assertThat(probes).isEmpty();
  }

  @Test
  void stopsAtTheBudgetWithWhatItNarrowedDownTo() {
    SearchResult result =
        new PolluterSearch(3).find(tests(16), recording(ran -> ran.contains("t15")));

    assertThat(probes).hasSize(3);
    assertThat(result).isInstanceOf(SearchResult.OutOfBudget.class);
    assertThat(((SearchResult.OutOfBudget) result).narrowedTo()).contains("t15").hasSize(8);
  }

  private Predicate<List<String>> recording(Predicate<List<String>> victimFails) {
    return ran -> {
      probes.add(ran);
      return victimFails.test(ran);
    };
  }

  private static List<String> tests(int count) {
    return IntStream.range(0, count).mapToObj(i -> "t" + i).toList();
  }
}
