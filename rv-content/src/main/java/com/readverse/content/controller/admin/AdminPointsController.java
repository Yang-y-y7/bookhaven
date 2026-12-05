package com.readverse.content.controller.admin;

import com.readverse.common.result.PageResult;
import com.readverse.common.result.R;
import com.readverse.content.dto.GoodsSaveRequest;
import com.readverse.content.entity.PointsExchangeOrder;
import com.readverse.content.entity.PointsGoods;
import com.readverse.content.service.PointsService;
import com.readverse.content.vo.ReconcileFixResultVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 积分管理接口：商品 CRUD、兑换订单查询、对账。
 */
@RestController
@RequestMapping("/api/admin/points")
@RequiredArgsConstructor
public class AdminPointsController {

    private final PointsService pointsService;

    /** 商品列表：管理端含下架商品。 */
    @GetMapping("/goods")
    @PreAuthorize("hasAuthority('points:goods:list')")
    public R<List<PointsGoods>> goods() {
        return R.ok(pointsService.allGoods());
    }

    /** 新建商品：saveGoods 传 null id 走插入分支。 */
    @PostMapping("/goods")
    @PreAuthorize("hasAuthority('points:goods:add')")
    public R<PointsGoods> create(@Valid @RequestBody GoodsSaveRequest request) {
        return R.ok(pointsService.saveGoods(null, request));
    }

    /** 更新商品：传 id 走更新分支，新建/更新复用同一 Service 方法。 */
    @PutMapping("/goods/{id}")
    @PreAuthorize("hasAuthority('points:goods:edit')")
    public R<PointsGoods> update(@PathVariable Long id, @Valid @RequestBody GoodsSaveRequest request) {
        return R.ok(pointsService.saveGoods(id, request));
    }

    /** 删除商品：物理删除，历史兑换订单仍保留商品 ID 可追溯。 */
    @DeleteMapping("/goods/{id}")
    @PreAuthorize("hasAuthority('points:goods:delete')")
    public R<Void> delete(@PathVariable Long id) {
        pointsService.deleteGoods(id);
        return R.ok();
    }

    /** 全部兑换订单分页（管理端视角，跨用户）。 */
    @GetMapping("/orders")
    @PreAuthorize("hasAuthority('points:order:list')")
    public R<PageResult<PointsExchangeOrder>> orders(@RequestParam(defaultValue = "1") long current,
                                                     @RequestParam(defaultValue = "10") long size) {
        return R.ok(pointsService.adminOrders(current, size));
    }

    /** 积分对账：聚合核对"流水求和 == 余额"，返回差异清单（空即全部一致）。 */
    @PostMapping("/reconcile")
    @PreAuthorize("hasAuthority('points:order:list')")
    public R<List<String>> reconcile() {
        // 流水是事实来源：对出差异可依据流水修正余额
        return R.ok(pointsService.reconcile());
    }

    /**
     * 一键修正对账差异：余额改回流水求和并留下 RECONCILE_FIX 流水。
     * 权限复用 points:order:list（对账与修正是同一个运维动作，不新增权限点）。
     */
    @PostMapping("/reconcile/fix")
    @PreAuthorize("hasAuthority('points:order:list')")
    public R<ReconcileFixResultVO> fixReconcile() {
        return R.ok(pointsService.fixReconcile());
    }
}
