package com.example.sqlagent.analytics;

import com.example.sqlagent.dto.ApiResponse;
import com.example.sqlagent.user.AdminAccessService;
import org.springframework.web.bind.annotation.*;
import static com.example.sqlagent.analytics.DashboardData.*;

@RestController
@RequestMapping("/api/admin/analytics")
public class DashboardController {
    private final AdminAccessService access;
    private final DashboardQueries queries;
    public DashboardController(AdminAccessService access, DashboardQueries queries) {
        this.access = access; this.queries = queries;
    }
    @GetMapping("/overview")
    public ApiResponse<Overview> overview(@RequestParam(defaultValue="7") int days) {
        access.requireAdmin();
        return ApiResponse.success(queries.overview(days));
    }
    @GetMapping("/users")
    public ApiResponse<Page<Row<Account>>> users(@RequestParam(defaultValue="7") int days,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size, @RequestParam(defaultValue="") String q) {
        access.requireAdmin();
        return ApiResponse.success(queries.users(days, page, size, q));
    }
    @GetMapping("/users/{uid}/sessions")
    public ApiResponse<Page<Row<Session>>> sessions(@PathVariable long uid, @RequestParam(defaultValue="7") int days,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size, @RequestParam(defaultValue="") String q) {
        access.requireAdmin();
        return ApiResponse.success(queries.sessions(uid, days, page, size, q));
    }
    @GetMapping("/users/{uid}/sessions/{sid}/turns")
    public ApiResponse<Page<Row<Turn>>> turns(@PathVariable long uid, @PathVariable long sid, @RequestParam(defaultValue="7") int days,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size, @RequestParam(defaultValue="") String q) {
        access.requireAdmin();
        return ApiResponse.success(queries.turns(uid, sid, days, page, size, q));
    }
    @GetMapping("/users/{uid}/sessions/{sid}/turns/{tid}/calls")
    public ApiResponse<CallPage> calls(@PathVariable long uid, @PathVariable long sid, @PathVariable long tid,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        access.requireAdmin();
        return ApiResponse.success(queries.calls(uid, sid, tid, page, size));
    }
}
