package com.midland.bar.Bar;

import com.midland.bar.Bar.Burudani.Quiz.OpenTriviaService;
import com.midland.bar.Bar.Burudani.Quiz.QuizService;
import com.midland.bar.Bar.Table.BarTable;
import com.midland.bar.Bar.Table.BarTableService;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

/** Chemsha Bongo (owner, 2026-11-28) - local DB sample data, rolled back; questions faked (no internet). */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
@Transactional
class QuizTest {
    @Autowired QuizService quiz;
    @Autowired BarTableService tables;
    @Autowired com.midland.bar.Bar.Table.TableActionsService calls;
    @Autowired UserRepository userRepository;
    @MockBean OpenTriviaService trivia;

    @BeforeEach
    void signIn() throws Exception {
        User user = userRepository.findByUsernameForAuthentication("METHEW@2026");
        assertNotNull(user, "sample user");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        when(trivia.fetch(anyInt(), any(), any())).thenReturn(List.of(
                new OpenTriviaService.Q("Capital of Tanzania?", List.of("Arusha", "Dodoma", "Mwanza", "Tanga"), 1, "Geography", "easy"),
                new OpenTriviaService.Q("2 + 2?", List.of("3", "5", "4", "22"), 2, "Math", "easy")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aGameRunsQuestionByQuestionAndNamesTheWinner() {
        tables.setCount(0);
        List<BarTable> two = tables.setCount(2).getData();
        String t1 = two.get(0).getToken(), t2 = two.get(1).getToken();

        Map<String, Object> g = quiz.create(Map.of("title", "Ijumaa", "prize", "Bia 1", "amount", 5, "seconds", 30)).getData();
        assertNotNull(g);
        String uid = (String) g.get("uid");
        assertEquals("READY", g.get("status"));
        assertEquals("NO_GAME", quiz.join(t1, "Juma").getMessage(), "nothing to join before the start");

        quiz.start(uid);
        assertEquals("JOIN_FIRST", quiz.answer(t1, "x", 1).getMessage());
        assertEquals("NAME_LENGTH", quiz.join(t1, "J").getMessage());
        quiz.join(t1, "Juma");
        quiz.join(t2, "Asha");

        Map<String, Object> view = quiz.view(t1).getData();
        Map<String, Object> q = (Map<String, Object>) view.get("question");
        assertNull(q.get("correct"), "the answer stays hidden while the time runs");
        String q1 = (String) q.get("uid");
        assertNotNull(quiz.answer(t1, q1, 1).getData(), "Juma right");
        assertEquals("ALREADY", quiz.answer(t1, q1, 2).getMessage(), "one answer per question");
        assertNotNull(quiz.answer(t2, q1, 0).getData(), "Asha wrong");

        quiz.next(uid);
        String q2 = (String) ((Map<String, Object>) quiz.view(t2).getData().get("question")).get("uid");
        assertEquals("QUESTION_CLOSED", quiz.answer(t2, q1, 1).getMessage(), "the old question is closed");
        quiz.answer(t2, q2, 2);
        quiz.answer(t1, q2, 2);

        Map<String, Object> done = quiz.next(uid).getData();
        assertEquals("ENDED", done.get("status"), "next after the last question ends the game");
        assertEquals("Juma", done.get("winnerName"), "two right beats one right");
        List<Map<String, Object>> board = (List<Map<String, Object>>) done.get("leaders");
        assertEquals(2, board.size());
        assertTrue((Integer) board.get(0).get("points") >= 10);
        assertFalse(board.get(0).containsKey("key"));
        assertEquals("Juma", ((Map<String, Object>) quiz.tv(two.get(0).getBranchUid()).get("game")).get("winnerName"));
        // The winner shows with the tables' calls, for whoever is at work to call them.
        var win = calls.openCalls().getData().stream().filter(c -> "WIN".equals(c.getKind())).toList();
        assertEquals(1, win.size());
        assertTrue(win.get(0).getNote().contains("Juma") && win.get(0).getNote().contains("Bia 1"));
        assertEquals(two.get(0).getName(), win.get(0).getTableName());
        List<Map<String, Object>> qs = (List<Map<String, Object>>) done.get("questions");
        assertEquals(List.of("Juma (" + two.get(0).getName() + ")"), qs.get(0).get("winners"));
    }
}
