package com.midland.bar.Bar.Burudani.Quiz;

import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Burudani > Chemsha Bongo, the owner's side (same permissions as Burudani TV). */
@RestController
@RequestMapping("/bar/burudani/quiz")
@RequiredArgsConstructor
public class QuizController {
    private final QuizService service;

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_SERVICE')")
    @GetMapping
    public Response<List<Map<String, Object>>> list() {
        return service.list();
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_SERVICE')")
    @GetMapping("/categories")
    public Response<Map<String, Object>> categories() {
        return service.categories();
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_SERVICE')")
    @GetMapping("/{uid}")
    public Response<Map<String, Object>> detail(@PathVariable String uid) {
        return service.detail(uid);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping
    public Response<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        return service.create(body);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/{uid}/start")
    public Response<Map<String, Object>> start(@PathVariable String uid) {
        return service.start(uid);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/{uid}/next")
    public Response<Map<String, Object>> next(@PathVariable String uid) {
        return service.next(uid);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/{uid}/end")
    public Response<Map<String, Object>> end(@PathVariable String uid) {
        return service.end(uid);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/{uid}/prizeGiven")
    public Response<Map<String, Object>> prizeGiven(@PathVariable String uid) {
        return service.prizeGiven(uid);
    }

    /** Add a question (the owner's own) or change one - before the start. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/{uid}/questions")
    public Response<Map<String, Object>> addQuestion(@PathVariable String uid, @RequestBody Map<String, Object> body) {
        return service.saveQuestion(uid, null, body);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/{uid}/questions/{qUid}")
    public Response<Map<String, Object>> editQuestion(@PathVariable String uid, @PathVariable String qUid, @RequestBody Map<String, Object> body) {
        return service.saveQuestion(uid, qUid, body);
    }

    /** The same for the app, whose client has no DELETE. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/{uid}/questions/{qUid}/delete")
    public Response<Map<String, Object>> deleteQuestionPost(@PathVariable String uid, @PathVariable String qUid) {
        return service.deleteQuestion(uid, qUid);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @DeleteMapping("/{uid}/questions/{qUid}")
    public Response<Map<String, Object>> deleteQuestion(@PathVariable String uid, @PathVariable String qUid) {
        return service.deleteQuestion(uid, qUid);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @DeleteMapping("/{uid}")
    public Response<Boolean> delete(@PathVariable String uid) {
        return service.delete(uid);
    }
}
