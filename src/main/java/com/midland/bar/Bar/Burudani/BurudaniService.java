package com.midland.bar.Bar.Burudani;

import com.midland.bar.Bar.Model.PriceRule;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Bar.Service.PriceRuleService;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Setting.Repository.BranchRepository;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Burudani TV: the branch's settings (POS Setting > Burudani) and what its TV shows. */
@Service
@RequiredArgsConstructor
public class BurudaniService {
    /** Premier League, La Liga, Serie A, Bundesliga, Ligue 1, Champions League, Europa League. */
    static final String DEFAULT_LEAGUES = "39,140,135,78,61,2,3";
    private static final String TOKEN_CHARS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final BurudaniRepository repository;
    private final FootballService football;
    private final PriceRuleService priceRules;
    private final BarServiceRepository barServiceRepository;
    private final BranchRepository branchRepository;
    private final com.midland.bar.Bar.Burudani.Quiz.QuizService quiz;

    // ------------------------------------------------------------ settings

    private BurudaniSetting mine() {
        String branch = LoggerUser.getBranchUIDOrMain();
        BurudaniSetting s = repository.findInBranch(branch).orElse(null);
        if (s == null) {
            s = new BurudaniSetting();
            s.setBranchUid(branch);
            s.setLeagues(DEFAULT_LEAGUES);
            s.setTvToken(newToken());
            s = repository.save(s);
        } else if (s.getTvToken() == null) {
            s.setTvToken(newToken());
            s = repository.save(s);
        }
        return s;
    }

    public Response<Map<String, Object>> settings() {
        return new Response<>(settingsOf(mine()));
    }

    private Map<String, Object> settingsOf(BurudaniSetting s) {
        Map<String, Object> m = new LinkedHashMap<>();
        String key = s.getFootballKey();
        m.put("hasKey", key != null && !key.isBlank());
        m.put("keyEnd", key != null && key.length() > 4 ? key.substring(key.length() - 4) : "");
        m.put("leagues", leagueIds(s));
        m.put("message", s.getMessage());
        m.put("showOffers", !Boolean.FALSE.equals(s.getShowOffers()));
        m.put("showFootball", !Boolean.FALSE.equals(s.getShowFootball()));
        m.put("tvToken", s.getTvToken());
        return m;
    }

    /**
     * {footballKey?, leagues: [ids], message, showOffers, showFootball}.
     * footballKey: left out = unchanged, "" = removed.
     */
    @SuppressWarnings("unchecked")
    public Response<Map<String, Object>> save(Map<String, Object> b) {
        BurudaniSetting s = mine();
        if (b.containsKey("footballKey")) {
            String key = b.get("footballKey") == null ? "" : b.get("footballKey").toString().trim();
            if (key.length() > 200)
                return new Response<>("API key ni ndefu mno");
            football.forget(s.getFootballKey());
            s.setFootballKey(key.isEmpty() ? null : key);
        }
        if (b.get("leagues") instanceof List<?> l) {
            List<String> ids = new ArrayList<>();
            for (Object o : l) {
                String id = String.valueOf(o).trim();
                if (id.matches("\\d{1,6}") && !ids.contains(id)) ids.add(id);
            }
            if (ids.size() > 40)
                return new Response<>("Chagua ligi zisizozidi 40");
            s.setLeagues(String.join(",", ids));
        }
        if (b.containsKey("message")) {
            String msg = b.get("message") == null ? "" : b.get("message").toString().trim();
            s.setMessage(msg.isEmpty() ? null : msg.length() > 500 ? msg.substring(0, 500) : msg);
        }
        if (b.get("showOffers") instanceof Boolean v) s.setShowOffers(v);
        if (b.get("showFootball") instanceof Boolean v) s.setShowFootball(v);
        return new Response<>(settingsOf(repository.save(s)));
    }

    /** A new TV link: the old one stops working. */
    public Response<Map<String, Object>> newLink() {
        BurudaniSetting s = mine();
        s.setTvToken(newToken());
        return new Response<>(settingsOf(repository.save(s)));
    }

    public Response<Map<String, Object>> leagues(String q) {
        BurudaniSetting s = mine();
        if (s.getFootballKey() == null)
            return new Response<>("Weka API key kwanza");
        String query = q == null ? "" : q.trim();
        if (query.length() < 3)
            return new Response<>("Andika angalau herufi 3");
        var found = football.leagues(s.getFootballKey(), query);
        if (found.error() != null)
            return new Response<>(found.error());
        return new Response<>(Map.of("leagues", found.leagues()));
    }

    // ------------------------------------------------------------ the TV

    /** The TV link (no login). */
    public Response<Map<String, Object>> tv(String token) {
        if (token == null || token.length() > 16)
            return new Response<>("TV_NOT_FOUND");
        return repository.findByToken(token.trim().toUpperCase())
                .map(s -> new Response<>(screen(s)))
                .orElseGet(() -> new Response<>("TV_NOT_FOUND"));
    }

    /** The same screen from inside POS (preview). */
    public Response<Map<String, Object>> preview() {
        return new Response<>(screen(mine()));
    }

    private Map<String, Object> screen(BurudaniSetting s) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("serverTime", LocalDateTime.now());
        branchRepository.findById(s.getBranchUid()).ifPresent(b -> out.put("branchName", b.getBranchName()));
        out.put("message", s.getMessage());

        Map<String, Object> ball = new LinkedHashMap<>();
        // Football only with the bar's own key (owner, 2026-11-28: the leagues were taken off the screens).
        boolean on = !Boolean.FALSE.equals(s.getShowFootball()) && s.getFootballKey() != null;
        ball.put("enabled", on);
        if (on && s.getFootballKey() == null) {
            ball.put("error", "NO_KEY");
            ball.put("games", List.of());
        } else if (on) {
            var games = football.today(s.getFootballKey());
            Set<Integer> wanted = new HashSet<>();
            for (String id : leagueIds(s)) wanted.add(Integer.parseInt(id));
            List<Map<String, Object>> mine = games.games().stream()
                    .filter(g -> wanted.isEmpty() || wanted.contains((Integer) g.get("leagueId")))
                    .toList();
            ball.put("error", games.error());
            ball.put("games", mine);
        }
        out.put("football", ball);

        List<Map<String, Object>> offers = new ArrayList<>();
        if (!Boolean.FALSE.equals(s.getShowOffers()))
            for (PriceRule r : priceRules.runningIn(s.getBranchUid())) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("name", r.getName());
                o.put("deal", deal(r));
                o.put("item", item(r));
                o.put("until", r.getEndTime() == null ? null : r.getEndTime().format(HM));
                offers.add(o);
            }
        out.put("offers", offers);
        // Chemsha Bongo going on: the TV shows the question and who leads.
        out.put("quiz", quiz.tv(s.getBranchUid()));
        return out;
    }

    private static String deal(PriceRule r) {
        return switch (r.getKind()) {
            case PriceRule.PERCENT -> "Punguzo " + r.getPercent() + "%";
            case PriceRule.PRICE -> "Sasa Tsh " + String.format("%,d", r.getPrice());
            case PriceRule.BUY_GET -> "Nunua " + r.getBuyQty() + " upate " + r.getFreeQty() + " bure";
            default -> "";
        };
    }

    private String item(PriceRule r) {
        if (r.getServiceUid() != null)
            return barServiceRepository.findById(r.getServiceUid()).map(sv -> sv.getServiceName()).orElse("");
        if (r.getCategory() != null && !r.getCategory().isBlank())
            return categoryName(r.getCategory());
        return "Vyote";
    }

    /** The TV speaks Kiswahili: an offer on a whole kind shows "Chakula", not "FOOD" (owner, 2026-12-15). */
    static String categoryName(String code) {
        return switch (code.trim().toUpperCase()) {
            case "DRINK" -> "Vinywaji";
            case "FOOD" -> "Chakula";
            case "SHISHA" -> "Shisha";
            case "POOL" -> "Pool";
            case "JUICE" -> "Juisi";
            default -> code;
        };
    }

    private static List<String> leagueIds(BurudaniSetting s) {
        String csv = s.getLeagues() == null ? DEFAULT_LEAGUES : s.getLeagues();
        return Arrays.stream(csv.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }

    private String newToken() {
        for (int tries = 0; tries < 20; tries++) {
            StringBuilder b = new StringBuilder(12);
            for (int i = 0; i < 12; i++) b.append(TOKEN_CHARS.charAt(RANDOM.nextInt(TOKEN_CHARS.length())));
            if (repository.findByToken(b.toString()).isEmpty()) return b.toString();
        }
        throw new IllegalStateException("Could not make a TV link");
    }
}
