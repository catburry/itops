package com.itops.agent.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itops.agent.common.ApiResult;
import com.itops.agent.dto.CommentDTO;
import com.itops.agent.dto.TicketAssignDTO;
import com.itops.agent.dto.TicketCreateDTO;
import com.itops.agent.dto.TicketQueryDTO;
import com.itops.agent.dto.TicketStatusDTO;
import com.itops.agent.service.TicketService;
import com.itops.agent.vo.CommentVO;
import com.itops.agent.vo.TicketDetailVO;
import com.itops.agent.vo.TicketVO;
import com.itops.agent.vo.UserVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tickets")
@RequiredArgsConstructor
public class TicketController {

    private final TicketService ticketService;

    @PostMapping
    public ApiResult<TicketVO> create(@Valid @RequestBody TicketCreateDTO dto) {
        return ApiResult.ok(ticketService.create(dto));
    }

    @GetMapping
    public ApiResult<Page<TicketVO>> page(TicketQueryDTO query) {
        return ApiResult.ok(ticketService.page(query));
    }

    @GetMapping("/agents")
    public ApiResult<List<UserVO>> agents() {
        return ApiResult.ok(ticketService.listAgents());
    }

    @GetMapping("/by-no/{ticketNo}")
    public ApiResult<TicketVO> byNo(@PathVariable String ticketNo) {
        return ApiResult.ok(ticketService.byNo(ticketNo));
    }

    @GetMapping("/{id}")
    public ApiResult<TicketDetailVO> detail(@PathVariable Long id) {
        return ApiResult.ok(ticketService.detail(id));
    }

    @PutMapping("/{id}/status")
    public ApiResult<TicketVO> updateStatus(@PathVariable Long id, @Valid @RequestBody TicketStatusDTO dto) {
        return ApiResult.ok(ticketService.updateStatus(id, dto.getStatus()));
    }

    @PutMapping("/{id}/assign")
    public ApiResult<TicketVO> assign(@PathVariable Long id, @Valid @RequestBody TicketAssignDTO dto) {
        return ApiResult.ok(ticketService.assign(id, dto.getAssigneeId()));
    }

    @PostMapping("/{id}/comments")
    public ApiResult<CommentVO> comment(@PathVariable Long id, @Valid @RequestBody CommentDTO dto) {
        return ApiResult.ok(ticketService.addComment(id, dto.getContent()));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        ticketService.delete(id);
        return ApiResult.ok(null);
    }
}
