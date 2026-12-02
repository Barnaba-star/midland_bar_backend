package com.midland.bar.Bar.Burudani.Quiz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.midland.bar.Bar.Table.BarTable;
import com.midland.bar.Bar.Table.TableActionsService;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Chemsha Bongo (owner, 2026-11-28): the owner makes a game from Open Trivia
 * DB questions, starts it and moves question by question in Burudani;
 * customers answer from their QR window under the name they type; the TV and
 * Burudani show the question, the answers coming in and who leads. Points: 10
 * for a right answer + up to 5 for speed. The prize is the owner's to give.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuizService {
    /** Open Trivia DB category ids offered in Burudani. */
    public static final Map<Integer, String> CATEGORIES = new LinkedHashMap<>();
    static {
        CATEGORIES.put(9, "General Knowledge");
        CATEGORIES.put(21, "Sports");
        CATEGORIES.put(22, "Geography");
        CATEGORIES.put(23, "History");
        CATEGORIES.put(12, "Music");
        CATEGORIES.put(11, "Film");
        CATEGORIES.put(14, "Television");
        CATEGORIES.put(17, "Science & Nature");
        CATEGORIES.put(18, "Computers");
        CATEGORIES.put(27, "Animals");
        CATEGORIES.put(10, "Books");
        CATEGORIES.put(28, "Vehicles");
    }
    private static final ObjectMapper JSON = new ObjectMapper();

    private final QuizGameRepository games;
    private final QuizQuestionRepository questions;
    private final QuizPlayerRepository players;
    private final QuizAnswerRepository answers;
    private final OpenTriviaService trivia;
    private final MyMemoryTranslator translator;
    private final TableActionsService tables;

    // ================================================================ owner

    public Response<List<Map<String, Object>>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (QuizGame g : games.recent(LoggerUser.getBranchUIDOrMain(), LocalDateTime.now().minusDays(7)))
            out.add(summary(g));
        return new Response<>(out);
    }

    public Response<Map<String, Object>> categories() {
        List<Map<String, Object>> list = new ArrayList<>();
        CATEGORIES.forEach((id, name) -> list.add(Map.of("id", id, "name", name)));
        return new Response<>(Map.of("categories", list));
    }

    /**
     * {title, prize, source API|MINE, amount 3..20 (API), category?, difficulty?,
     * lang sw|en, options 2..15, seconds 5..3600 (owner 2026-12-03: up to an hour)}. MINE starts empty - the owner
     * writes the questions (Kiswahili, up to 15 answers each).
     */
    @Transactional
    public Response<Map<String, Object>> create(Map<String, Object> b) {
        String title = text(b.get("title"), 80);
        boolean mine = "MINE".equalsIgnoreCase(String.valueOf(b.get("source")));
        int amount = num(b.get("amount"), 10);
        int seconds = num(b.get("seconds"), 30);
        int optionCount = num(b.get("options"), 4);
        boolean swahili = !"en".equalsIgnoreCase(String.valueOf(b.get("lang")));
        if (!mine && (amount < 3 || amount > 20))
            return new Response<>("Idadi ya maswali iwe kati ya 3 na 20");
        if (seconds < 5 || seconds > 3600)
            return new Response<>("Muda wa kila swali uwe kati ya sekunde 5 na saa 1 (dakika 60)");
        if (optionCount < 2 || optionCount > 15)
            return new Response<>("Majibu ya kuchagua yawe kati ya 2 na 15");
        Integer category = b.get("category") == null || b.get("category").toString().isBlank() ? null : num(b.get("category"), 0);
        if (category != null && !CATEGORIES.containsKey(category))
            return new Response<>("Kundi la maswali halijulikani");
        String difficulty = b.get("difficulty") == null ? null : b.get("difficulty").toString().toLowerCase();
        if (difficulty != null && !List.of("easy", "medium", "hard").contains(difficulty)) difficulty = null;

        List<OpenTriviaService.Q> made = new ArrayList<>();
        String note = null;
        if (!mine) {
            List<OpenTriviaService.Q> got;
            try {
                // More than 4 answers: other questions' answers of the same kind are the extra wrong ones.
                int ask = optionCount > 4 ? Math.min(50, Math.max(amount * 3, amount + 15)) : amount;
                try {
                    got = trivia.fetch(ask, category, difficulty);
                } catch (IllegalStateException few) {
                    if (ask == amount) throw few;
                    got = trivia.fetch(amount, category, difficulty);
                }
            } catch (IllegalStateException e) {
                return new Response<>(e.getMessage());
            } catch (Exception e) {
                log.warn("Open Trivia DB failed: {}", e.getMessage());
                return new Response<>("Haikufikia huduma ya maswali (Open Trivia DB) - angalia internet, jaribu tena");
            }
            made = withOptions(got.subList(0, Math.min(amount, got.size())), got, optionCount);
            if (swahili) {
                List<OpenTriviaService.Q> sw = translate(made);
                if (sw == null) note = "Tafsiri ya Kiswahili imeshindikana leo (huduma ya bure imejaa) - maswali yako kwa Kiingereza; unaweza kuyahariri";
                else made = sw;
            }
        }
        String branch = LoggerUser.getBranchUIDOrMain();
        QuizGame g = new QuizGame();
        g.setBranchUid(branch);
        g.setTitle(title == null ? "Chemsha Bongo" : title);
        g.setPrize(text(b.get("prize"), 120));
        g.setSeconds(seconds);
        g.setQuestionCount(made.size());
        g.setCategoryName(mine ? "Maswali yangu" : category == null ? "Mchanganyiko" : CATEGORIES.get(category));
        g.setDifficulty(difficulty);
        g.setMadeAt(LocalDateTime.now());
        g = games.save(g);
        int i = 0;
        for (OpenTriviaService.Q q : made) {
            QuizQuestion row = new QuizQuestion();
            row.setBranchUid(branch);
            row.setGameUid(g.getUid());
            row.setIdx(i++);
            row.setText(q.text().length() > 1000 ? q.text().substring(0, 1000) : q.text());
            try {
                row.setOptionsJson(JSON.writeValueAsString(q.options()));
            } catch (Exception e) {
                continue;
            }
            row.setCorrect(q.correct());
            row.setCategory(q.category());
            row.setDifficulty(q.difficulty());
            questions.save(row);
        }
        Map<String, Object> out = detailOf(g);
        if (note != null) out.put("note", note);
        return new Response<>(out);
    }

    /** [n] answers per question: its own, cut or topped up with other questions' answers. */
    static List<OpenTriviaService.Q> withOptions(List<OpenTriviaService.Q> chosen, List<OpenTriviaService.Q> pool, int n) {
        List<String> spare = new ArrayList<>();
        for (OpenTriviaService.Q p : pool)
            for (String o : p.options()) if (!spare.contains(o)) spare.add(o);
        List<OpenTriviaService.Q> out = new ArrayList<>();
        Random rnd = new Random();
        for (OpenTriviaService.Q q : chosen) {
            String right = q.options().get(q.correct());
            List<String> wrong = new ArrayList<>();
            for (String o : q.options()) if (!o.equals(right)) wrong.add(o);
            Collections.shuffle(wrong, rnd);
            while (wrong.size() > n - 1) wrong.remove(wrong.size() - 1);
            List<String> extra = new ArrayList<>(spare);
            Collections.shuffle(extra, rnd);
            for (String o : extra) {
                if (wrong.size() >= n - 1) break;
                if (!o.equalsIgnoreCase(right) && wrong.stream().noneMatch(o::equalsIgnoreCase)) wrong.add(o);
            }
            List<String> all = new ArrayList<>(wrong);
            all.add(right);
            Collections.shuffle(all, rnd);
            out.add(new OpenTriviaService.Q(q.text(), all, all.indexOf(right), q.category(), q.difficulty()));
        }
        return out;
    }

    /** Every question and answer in Kiswahili, or null when the free service refused. */
    private List<OpenTriviaService.Q> translate(List<OpenTriviaService.Q> qs) {
        List<String> flat = new ArrayList<>();
        for (OpenTriviaService.Q q : qs) {
            flat.add(q.text());
            flat.addAll(q.options());
        }
        List<String> sw = translator.toSwahili(flat);
        if (sw == null) return null;
        List<OpenTriviaService.Q> out = new ArrayList<>();
        int k = 0;
        for (OpenTriviaService.Q q : qs) {
            String text = sw.get(k++);
            List<String> opts = new ArrayList<>();
            for (int i = 0; i < q.options().size(); i++) opts.add(sw.get(k++));
            // Two answers translated the same: keep the English for the second, the choice must stay clear.
            for (int i = 0; i < opts.size(); i++)
                for (int j = 0; j < i; j++)
                    if (opts.get(i).equalsIgnoreCase(opts.get(j))) opts.set(i, q.options().get(i));
            out.add(new OpenTriviaService.Q(text, opts, q.correct(), q.category(), q.difficulty()));
        }
        return out;
    }

    /**
     * Add (qUid null) or change a question while the game has not started:
     * {text, options: [2..15], correct}. The owner's own questions, or a fix to a translation.
     */
    @Transactional
    @SuppressWarnings("unchecked")
    public Response<Map<String, Object>> saveQuestion(String gameUid, String qUid, Map<String, Object> b) {
        QuizGame g = mine(gameUid);
        if (g == null) return new Response<>("Mchezo haupo");
        if (!QuizGame.READY.equals(g.getStatus())) return new Response<>("Maswali yanabadilishwa kabla ya kuanza mchezo tu");
        String text = text(b.get("text"), 1000);
        if (text == null) return new Response<>("Andika swali");
        List<String> opts = new ArrayList<>();
        if (b.get("options") instanceof List<?> l)
            for (Object o : l) {
                String t = text(o, 200);
                if (t != null) opts.add(t);
            }
        if (opts.size() < 2 || opts.size() > 15) return new Response<>("Weka majibu ya kuchagua kati ya 2 na 15");
        if (new HashSet<>(opts.stream().map(String::toLowerCase).toList()).size() != opts.size())
            return new Response<>("Majibu mawili yanafanana");
        int correct = num(b.get("correct"), -1);
        if (correct < 0 || correct >= opts.size()) return new Response<>("Chagua jibu sahihi");
        List<QuizQuestion> qs = questions.ofGame(g.getUid());
        if (qUid == null && qs.size() >= 50) return new Response<>("Maswali yasizidi 50 kwa mchezo mmoja");
        QuizQuestion q = qUid == null ? new QuizQuestion()
                : qs.stream().filter(x -> x.getUid().equals(qUid)).findFirst().orElse(null);
        if (q == null) return new Response<>("Swali halipo");
        if (qUid == null) {
            q.setBranchUid(g.getBranchUid());
            q.setGameUid(g.getUid());
            q.setIdx(qs.size());
            q.setCategory("Maswali yangu");
        }
        q.setText(text);
        try {
            q.setOptionsJson(JSON.writeValueAsString(opts));
        } catch (Exception e) {
            return new Response<>("Majibu hayakusomeka");
        }
        q.setCorrect(correct);
        questions.save(q);
        g.setQuestionCount(questions.ofGame(g.getUid()).size());
        return new Response<>(detailOf(games.save(g)));
    }

    @Transactional
    public Response<Map<String, Object>> deleteQuestion(String gameUid, String qUid) {
        QuizGame g = mine(gameUid);
        if (g == null) return new Response<>("Mchezo haupo");
        if (!QuizGame.READY.equals(g.getStatus())) return new Response<>("Maswali yanabadilishwa kabla ya kuanza mchezo tu");
        List<QuizQuestion> qs = questions.ofGame(g.getUid());
        QuizQuestion q = qs.stream().filter(x -> x.getUid().equals(qUid)).findFirst().orElse(null);
        if (q == null) return new Response<>("Swali halipo");
        q.delete();
        questions.save(q);
        int i = 0;
        for (QuizQuestion x : questions.ofGame(g.getUid())) {
            x.setIdx(i++);
            questions.save(x);
        }
        g.setQuestionCount(i);
        return new Response<>(detailOf(games.save(g)));
    }

    @Transactional
    public Response<Map<String, Object>> start(String uid) {
        QuizGame g = mine(uid);
        if (g == null) return new Response<>("Mchezo haupo");
        if (!QuizGame.READY.equals(g.getStatus())) return new Response<>("Mchezo huu umeshaanza au umeisha");
        if (!games.live(g.getBranchUid()).isEmpty()) return new Response<>("Kuna mchezo mwingine unaoendelea - umalize kwanza");
        if (questions.ofGame(g.getUid()).isEmpty()) return new Response<>("Ongeza angalau swali moja kwanza");
        LocalDateTime now = LocalDateTime.now();
        g.setStatus(QuizGame.LIVE);
        g.setStartedAt(now);
        g.setCurrentIndex(0);
        g.setQuestionStartedAt(now);
        return new Response<>(detailOf(games.save(g)));
    }

    @Transactional
    public Response<Map<String, Object>> next(String uid) {
        QuizGame g = mine(uid);
        if (g == null) return new Response<>("Mchezo haupo");
        if (!QuizGame.LIVE.equals(g.getStatus())) return new Response<>("Mchezo hauendelei");
        if (g.getCurrentIndex() + 1 >= questions.ofGame(g.getUid()).size())
            return end(uid);
        g.setCurrentIndex(g.getCurrentIndex() + 1);
        g.setQuestionStartedAt(LocalDateTime.now());
        return new Response<>(detailOf(games.save(g)));
    }

    @Transactional
    public Response<Map<String, Object>> end(String uid) {
        QuizGame g = mine(uid);
        if (g == null) return new Response<>("Mchezo haupo");
        if (QuizGame.ENDED.equals(g.getStatus())) return new Response<>(detailOf(g));
        g.setStatus(QuizGame.ENDED);
        g.setEndedAt(LocalDateTime.now());
        List<Map<String, Object>> board = leaders(g);
        boolean won = !board.isEmpty() && ((Integer) board.get(0).get("points")) > 0;
        if (won) {
            g.setWinnerName((String) board.get(0).get("name"));
            g.setWinnerTable((String) board.get(0).get("table"));
        }
        g = games.save(g);
        // Whoever is at work sees it with the tables' calls (full alarm) and calls them (owner, 2026-11-28).
        if (won)
            tables.announceWinner((String) board.get(0).get("key"), g.getWinnerName() + " ameshinda " + g.getTitle()
                    + " (" + board.get(0).get("points") + " pt)" + (g.getPrize() != null ? " - zawadi: " + g.getPrize() : "") + " - mwite");
        return new Response<>(detailOf(g));
    }

    @Transactional
    public Response<Map<String, Object>> prizeGiven(String uid) {
        QuizGame g = mine(uid);
        if (g == null) return new Response<>("Mchezo haupo");
        g.setPrizeGiven(true);
        return new Response<>(detailOf(games.save(g)));
    }

    @Transactional
    public Response<Boolean> delete(String uid) {
        QuizGame g = mine(uid);
        if (g == null) return new Response<>("Mchezo haupo");
        if (QuizGame.LIVE.equals(g.getStatus())) return new Response<>("Maliza mchezo kwanza");
        g.delete();
        games.save(g);
        return new Response<>(true);
    }

    public Response<Map<String, Object>> detail(String uid) {
        QuizGame g = mine(uid);
        return g == null ? new Response<>("Mchezo haupo") : new Response<>(detailOf(g));
    }

    private QuizGame mine(String uid) {
        String branch = LoggerUser.getBranchUIDOrMain();
        return games.findById(uid).filter(g -> branch.equals(g.getBranchUid()) && Boolean.TRUE.equals(g.getIsActive())).orElse(null);
    }

    /** Everything the owner's screen shows: each question with how it was answered, and the board. */
    private Map<String, Object> detailOf(QuizGame g) {
        Map<String, Object> out = summary(g);
        List<QuizQuestion> qs = questions.ofGame(g.getUid());
        List<QuizAnswer> all = answers.ofGame(g.getUid());
        Map<String, QuizPlayer> who = new HashMap<>();
        for (QuizPlayer p : players.ofGame(g.getUid())) who.put(p.getPlayerKey(), p);
        List<Map<String, Object>> qOut = new ArrayList<>();
        for (QuizQuestion q : qs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", q.getUid());
            m.put("idx", q.getIdx());
            m.put("text", q.getText());
            m.put("options", options(q));
            m.put("correct", q.getCorrect());
            int[] counts = new int[Math.max(1, options(q).size())];
            List<Map<String, Object>> list = new ArrayList<>();
            for (QuizAnswer a : all) {
                if (!q.getUid().equals(a.getQuestionUid())) continue;
                if (a.getChoice() != null && a.getChoice() >= 0 && a.getChoice() < counts.length) counts[a.getChoice()]++;
                QuizPlayer p = who.get(a.getPlayerKey());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", p == null ? "?" : p.getName());
                row.put("table", p == null ? "" : p.getTableName());
                row.put("choice", a.getChoice());
                row.put("correct", a.getCorrect());
                row.put("points", a.getPoints());
                row.put("seconds", a.getMillis() == null ? null : Math.round(a.getMillis() / 100.0) / 10.0);
                list.add(row);
            }
            list.sort(Comparator.comparing(r -> (Double) (r.get("seconds") == null ? 999.0 : r.get("seconds"))));
            m.put("counts", counts);
            m.put("answers", list);
            m.put("winners", list.stream().filter(r -> Boolean.TRUE.equals(r.get("correct")))
                    .map(r -> r.get("name") + " (" + r.get("table") + ")").toList());
            qOut.add(m);
        }
        out.put("questions", qOut);
        out.put("players", who.size());
        List<Map<String, Object>> board = leaders(g);
        for (Map<String, Object> row : board) row.remove("key");
        out.put("leaders", board);
        return out;
    }

    private Map<String, Object> summary(QuizGame g) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uid", g.getUid());
        m.put("title", g.getTitle());
        m.put("prize", g.getPrize());
        m.put("status", g.getStatus());
        m.put("seconds", g.getSeconds());
        m.put("total", g.getQuestionCount());
        m.put("index", g.getCurrentIndex());
        m.put("category", g.getCategoryName());
        m.put("difficulty", g.getDifficulty());
        m.put("madeAt", g.getMadeAt());
        m.put("endsInMs", endsInMs(g));
        m.put("winnerName", g.getWinnerName());
        m.put("winnerTable", g.getWinnerTable());
        m.put("prizeGiven", Boolean.TRUE.equals(g.getPrizeGiven()));
        return m;
    }

    // ============================================================ customers

    /** The QR window's Burudani: the game going on (or just finished) in this branch. */
    public Response<Map<String, Object>> view(String token) {
        BarTable t = tables.resolve(token).orElse(null);
        if (t == null) return new Response<>("TABLE_NOT_FOUND");
        return new Response<>(screen(t.getBranchUid(), t.getUid()));
    }

    /** {name}: the name shown on the TV and the board. */
    @Transactional
    public Response<Map<String, Object>> join(String token, String rawName) {
        BarTable t = tables.resolve(token).orElse(null);
        if (t == null) return new Response<>("TABLE_NOT_FOUND");
        QuizGame g = current(t.getBranchUid());
        if (g == null || QuizGame.ENDED.equals(g.getStatus())) return new Response<>("NO_GAME");
        String name = rawName == null ? "" : rawName.trim().replaceAll("\\s+", " ");
        if (name.length() < 2 || name.length() > 20) return new Response<>("NAME_LENGTH");
        QuizPlayer p = players.find(g.getUid(), t.getUid()).orElseGet(QuizPlayer::new);
        p.setBranchUid(t.getBranchUid());
        p.setGameUid(g.getUid());
        p.setPlayerKey(t.getUid());
        p.setName(name);
        p.setTableName(t.getName());
        if (p.getJoinedAt() == null) p.setJoinedAt(LocalDateTime.now());
        players.save(p);
        return new Response<>(screen(t.getBranchUid(), t.getUid()));
    }

    /** {questionUid, choice 0..3}: once per question, while its time runs. */
    @Transactional
    public Response<Map<String, Object>> answer(String token, String questionUid, Integer choice) {
        BarTable t = tables.resolve(token).orElse(null);
        if (t == null) return new Response<>("TABLE_NOT_FOUND");
        QuizGame g = current(t.getBranchUid());
        if (g == null || !QuizGame.LIVE.equals(g.getStatus())) return new Response<>("NO_GAME");
        if (players.find(g.getUid(), t.getUid()).isEmpty()) return new Response<>("JOIN_FIRST");
        List<QuizQuestion> qs = questions.ofGame(g.getUid());
        if (g.getCurrentIndex() < 0 || g.getCurrentIndex() >= qs.size()) return new Response<>("NO_QUESTION");
        QuizQuestion q = qs.get(g.getCurrentIndex());
        if (!q.getUid().equals(questionUid)) return new Response<>("QUESTION_CLOSED");
        long ms = Duration.between(g.getQuestionStartedAt(), LocalDateTime.now()).toMillis();
        // A second of grace for the phone's network.
        if (ms > g.getSeconds() * 1000L + 1000) return new Response<>("TIME_UP");
        if (choice == null || choice < 0 || choice >= options(q).size()) return new Response<>("BAD_CHOICE");
        if (answers.find(q.getUid(), t.getUid()).isPresent()) return new Response<>("ALREADY");
        boolean right = choice.equals(q.getCorrect());
        QuizAnswer a = new QuizAnswer();
        a.setBranchUid(t.getBranchUid());
        a.setGameUid(g.getUid());
        a.setQuestionUid(q.getUid());
        a.setPlayerKey(t.getUid());
        a.setChoice(choice);
        a.setCorrect(right);
        long clamped = Math.max(0, Math.min(ms, g.getSeconds() * 1000L));
        a.setMillis(clamped);
        a.setPoints(right ? 10 + (int) Math.floor(5.0 * (1 - clamped / (g.getSeconds() * 1000.0))) : 0);
        a.setAnsweredAt(LocalDateTime.now());
        answers.save(a);
        return new Response<>(screen(t.getBranchUid(), t.getUid()));
    }

    /** For the TV (no player). */
    public Map<String, Object> tv(String branchUid) {
        return screen(branchUid, null);
    }

    /** The live game, or the last one ended within two hours. */
    private QuizGame current(String branchUid) {
        List<QuizGame> live = games.live(branchUid);
        if (!live.isEmpty()) return live.get(0);
        return games.recent(branchUid, LocalDateTime.now().minusHours(12)).stream()
                .filter(g -> QuizGame.ENDED.equals(g.getStatus()) && g.getEndedAt() != null
                        && g.getEndedAt().isAfter(LocalDateTime.now().minusHours(2)))
                .findFirst().orElse(null);
    }

    private Map<String, Object> screen(String branchUid, String playerKey) {
        Map<String, Object> out = new LinkedHashMap<>();
        QuizGame g = current(branchUid);
        if (g == null) {
            out.put("game", null);
            return out;
        }
        Map<String, Object> game = new LinkedHashMap<>();
        game.put("title", g.getTitle());
        game.put("prize", g.getPrize());
        game.put("status", g.getStatus());
        game.put("total", g.getQuestionCount());
        game.put("index", g.getCurrentIndex());
        game.put("seconds", g.getSeconds());
        game.put("winnerName", g.getWinnerName());
        game.put("winnerTable", g.getWinnerTable());
        out.put("game", game);
        List<QuizQuestion> qs = questions.ofGame(g.getUid());
        if (QuizGame.LIVE.equals(g.getStatus()) && g.getCurrentIndex() >= 0 && g.getCurrentIndex() < qs.size()) {
            QuizQuestion q = qs.get(g.getCurrentIndex());
            long left = endsInMs(g);
            Map<String, Object> qm = new LinkedHashMap<>();
            qm.put("uid", q.getUid());
            qm.put("text", q.getText());
            qm.put("options", options(q));
            qm.put("category", q.getCategory());
            qm.put("endsInMs", left);
            qm.put("open", left > 0);
            // The right answer only once the time is up - no telling the next table.
            qm.put("correct", left > 0 ? null : q.getCorrect());
            long answered = answers.ofGame(g.getUid()).stream().filter(a -> q.getUid().equals(a.getQuestionUid())).count();
            qm.put("answered", answered);
            if (playerKey != null)
                answers.find(q.getUid(), playerKey).ifPresent(a -> {
                    qm.put("myChoice", a.getChoice());
                    if (left <= 0) qm.put("myPoints", a.getPoints());
                });
            out.put("question", qm);
        }
        List<Map<String, Object>> board = leaders(g);
        out.put("leaders", board.size() > 10 ? board.subList(0, 10) : board);
        if (playerKey != null) {
            Map<String, Object> me = new LinkedHashMap<>();
            players.find(g.getUid(), playerKey).ifPresent(p -> me.put("name", p.getName()));
            for (int i = 0; i < board.size(); i++)
                if (playerKey.equals(board.get(i).get("key"))) {
                    me.put("points", board.get(i).get("points"));
                    me.put("rank", i + 1);
                }
            out.put("me", me);
        }
        // The player key stays on the server.
        for (Map<String, Object> row : board) row.remove("key");
        return out;
    }

    /** Points per player (right answers + speed), fastest first on a tie. */
    private List<Map<String, Object>> leaders(QuizGame g) {
        Map<String, int[]> points = new HashMap<>();
        Map<String, long[]> time = new HashMap<>();
        // Points of a question still running are not shown yet (no hints to the next table).
        List<QuizQuestion> qs = questions.ofGame(g.getUid());
        String running = QuizGame.LIVE.equals(g.getStatus()) && endsInMs(g) > 0 && g.getCurrentIndex() >= 0 && g.getCurrentIndex() < qs.size()
                ? qs.get(g.getCurrentIndex()).getUid() : null;
        for (QuizAnswer a : answers.ofGame(g.getUid())) {
            if (a.getQuestionUid().equals(running)) continue;
            points.computeIfAbsent(a.getPlayerKey(), k -> new int[2]);
            time.computeIfAbsent(a.getPlayerKey(), k -> new long[1]);
            points.get(a.getPlayerKey())[0] += a.getPoints() == null ? 0 : a.getPoints();
            if (Boolean.TRUE.equals(a.getCorrect())) {
                points.get(a.getPlayerKey())[1]++;
                time.get(a.getPlayerKey())[0] += a.getMillis() == null ? 0 : a.getMillis();
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (QuizPlayer p : players.ofGame(g.getUid())) {
            int[] pts = points.getOrDefault(p.getPlayerKey(), new int[2]);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", p.getPlayerKey());
            m.put("name", p.getName());
            m.put("table", p.getTableName());
            m.put("points", pts[0]);
            m.put("right", pts[1]);
            m.put("ms", time.getOrDefault(p.getPlayerKey(), new long[1])[0]);
            out.add(m);
        }
        out.sort(Comparator.<Map<String, Object>>comparingInt(m -> -(Integer) m.get("points"))
                .thenComparingLong(m -> (Long) m.get("ms")));
        for (Map<String, Object> m : out) m.remove("ms");
        return out;
    }

    private static long endsInMs(QuizGame g) {
        if (!QuizGame.LIVE.equals(g.getStatus()) || g.getQuestionStartedAt() == null) return 0;
        long left = g.getSeconds() * 1000L - Duration.between(g.getQuestionStartedAt(), LocalDateTime.now()).toMillis();
        return Math.max(0, left);
    }

    @SuppressWarnings("unchecked")
    private static List<String> options(QuizQuestion q) {
        try {
            return JSON.readValue(q.getOptionsJson(), List.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String text(Object o, int max) {
        if (o == null) return null;
        String s = o.toString().trim();
        if (s.isEmpty()) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static int num(Object o, int dflt) {
        if (o instanceof Number n) return n.intValue();
        try {
            return o == null ? dflt : Integer.parseInt(o.toString().trim());
        } catch (NumberFormatException e) {
            return dflt;
        }
    }
}
