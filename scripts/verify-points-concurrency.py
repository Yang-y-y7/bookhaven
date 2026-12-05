#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""积分链路并发验收脚本（TICKET 09）。

前置条件（脚本会自检）：
  * 后端实例必须**关闭限流**（rv.rate-limit.enabled=false）；USER 5 次/分钟会让「库存 50 抢到 50」永远不可达。
  * MySQL / Redis 已启动，实例连着真实库（默认 docker rv-mysql，端口 13306）。

用法：
  python scripts/verify-points-concurrency.py
  RV_BASE=http://localhost:18080 RV_MYSQL=rv-mysql python scripts/verify-points-concurrency.py

只依赖标准库：HTTP 用 urllib，SQL 用 `docker exec ... mysql`。
"""
import json
import os
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor

BASE = os.environ.get("RV_BASE", "http://localhost:18080")
MYSQL_CONTAINER = os.environ.get("RV_MYSQL", "rv-mysql")
MYSQL_USER = os.environ.get("RV_MYSQL_USER", "root")
MYSQL_PASSWORD = os.environ.get("RV_MYSQL_PASSWORD", "123456")
MYSQL_DB = os.environ.get("RV_MYSQL_DB", "readverse")
CONCURRENCY = int(os.environ.get("RV_CONCURRENCY", "100"))

RUN = str(int(time.time()))


# ---------------------------------------------------------------- 基础设施
def http(method, path, body=None, token=None, timeout=120):
    """返回 (http_status, payload_dict)；非 2xx 也解析 body，便于按 code 归类。"""
    data = None if body is None else json.dumps(body).encode("utf-8")
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as err:
        raw = err.read().decode("utf-8") or "{}"
        try:
            return err.code, json.loads(raw)
        except json.JSONDecodeError:
            return err.code, {"raw": raw}


def sql(query):
    """在容器内执行 SQL，返回去掉表头的行列表（每行是字符串列表）。"""
    cmd = ["docker", "exec", MYSQL_CONTAINER, "mysql", "-u" + MYSQL_USER, "-p" + MYSQL_PASSWORD,
           "-D", MYSQL_DB, "-N", "-B", "-e", query]
    proc = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if proc.returncode != 0:
        raise RuntimeError("SQL failed: %s\n%s" % (query, proc.stderr))
    return [line.split("\t") for line in proc.stdout.splitlines() if line]


def scalar(query):
    rows = sql(query)
    return rows[0][0] if rows else None


def register(prefix):
    username = "%s_%s" % (prefix, RUN)
    status, body = http("POST", "/api/auth/register",
                        {"username": username, "password": "Verify@123", "nickname": username})
    assert status == 200 and body.get("code") == 0, "注册失败: %s %s" % (status, body)
    # 注意：Jackson 把 Long 序列化成字符串，落库比较前统一转 int
    return username, int(body["data"]["id"])


def login(username, password):
    status, body = http("POST", "/api/auth/login", {"username": username, "password": password})
    assert status == 200 and body.get("code") == 0, "登录失败: %s %s" % (status, body)
    return body["data"]["accessToken"]


def seed_balance(user_id, balance, tag):
    """预置余额必须同时写等额 TEST_SEED 流水：否则对账立刻检出差异（票面要求）。"""
    sql("INSERT INTO reader_points_account(user_id, balance, total_earned, total_spent, version) "
        "VALUES(%d, %d, %d, 0, 0) "
        "ON DUPLICATE KEY UPDATE balance = %d, total_earned = %d, total_spent = 0"
        % (user_id, balance, balance, balance, balance))
    sql("INSERT INTO reader_points_log(user_id, change_amount, balance_after, biz_type, biz_id, remark) "
        "VALUES(%d, %d, %d, 'TEST_SEED', %d, '并发验收预置余额 %s')"
        % (user_id, balance, balance, user_id, tag))


def run_parallel(n, fn):
    """n 个线程同一时刻起跑（Barrier 卡齐），返回每次调用的 (status, code) 列表。"""
    barrier = threading.Barrier(n)
    results = [None] * n
    lock = threading.Lock()
    unexpected = []

    def wrapper(idx):
        try:
            barrier.wait(timeout=60)
            results[idx] = fn(idx)
        except Exception as exc:  # noqa: BLE001 - 汇总异常而不是中断整轮
            with lock:
                unexpected.append(repr(exc))
            results[idx] = (-1, -1)

    with ThreadPoolExecutor(max_workers=n) as pool:
        list(pool.map(wrapper, range(n)))
    if unexpected:
        print("    线程级异常 %d 条，样例: %s" % (len(unexpected), unexpected[0]))
    return results


def tally(results):
    counts = {}
    for status, code in results:
        counts[(status, code)] = counts.get((status, code), 0) + 1
    return counts


def pick(results, status, code):
    return sum(1 for s, c in results if s == status and c == code)


FAILURES = []


def check(label, ok, detail):
    print("    [%s] %s — %s" % ("PASS" if ok else "FAIL", label, detail))
    if not ok:
        FAILURES.append("%s: %s" % (label, detail))


# ---------------------------------------------------------------- 场景
def scenario_reconcile_clean():
    print("\n[0] 前置：对账必须为空（防止被「一键修正」打断或残留差异污染结论）")
    admin_token = login("admin", "Admin@123")
    status, body = http("POST", "/api/admin/points/reconcile", token=admin_token)
    diffs = body.get("data") or []
    check("对账无差异", status == 200 and body.get("code") == 0 and len(diffs) == 0,
          "http=%s 差异=%d %s" % (status, len(diffs), diffs[:3]))
    return diffs


def scenario_sign_in():
    print("\n[1] %d 路并发签到（同一用户同一天）" % CONCURRENCY)
    username, user_id = register("pv_sign")
    token = login(username, "Verify@123")

    results = run_parallel(CONCURRENCY, lambda i: _sign_in(token))
    counts = tally(results)
    ok = pick(results, 200, 0)
    dup = pick(results, 400, 60003)
    limited = pick(results, 429, 42901)
    balance = int(scalar("SELECT balance FROM reader_points_account WHERE user_id = %d" % user_id))
    ledgers = int(scalar("SELECT COUNT(*) FROM reader_points_log WHERE user_id = %d AND biz_type = 'SIGN_IN'" % user_id))
    sign_rows = int(scalar("SELECT COUNT(*) FROM reader_sign_in WHERE user_id = %d" % user_id))
    print("    分布: %s" % counts)
    check("成功恰好 1 次", ok == 1, "成功=%d" % ok)
    check("其余为重复签到", dup == CONCURRENCY - 1, "60003=%d" % dup)
    check("无限流拦截（实例须关闭限流）", limited == 0, "429=%d" % limited)
    check("余额 = 5", balance == 5, "balance=%d" % balance)
    check("SIGN_IN 流水 1 条", ledgers == 1, "流水=%d" % ledgers)
    check("签到记录 1 行", sign_rows == 1, "sign_in=%d" % sign_rows)
    return user_id


def _sign_in(token):
    status, body = http("POST", "/api/portal/sign-in", token=token)
    return status, body.get("code")


def scenario_same_key():
    print("\n[2] %d 路同键兑换（同一用户 + 同一 Idempotency-Key）" % CONCURRENCY)
    username, user_id = register("pv_samekey")
    token = login(username, "Verify@123")
    seed_balance(user_id, 1000, "samekey")
    chapter_id = int(scalar("SELECT id FROM content_chapter ORDER BY id LIMIT 1"))
    key = "idem-%s-samekey" % RUN

    payload = {"goodsId": 1, "targetId": chapter_id, "idempotencyKey": key}
    results = run_parallel(CONCURRENCY, lambda i: _exchange(token, payload))
    counts = tally(results)
    orders = int(scalar("SELECT COUNT(*) FROM points_exchange_order WHERE user_id = %d AND idempotency_key = '%s'"
                        % (user_id, key)))
    balance = int(scalar("SELECT balance FROM reader_points_account WHERE user_id = %d" % user_id))
    entitlements = int(scalar("SELECT COUNT(*) FROM reader_entitlement WHERE user_id = %d" % user_id))
    order_nos = int(scalar("SELECT COUNT(DISTINCT order_no) FROM points_exchange_order WHERE user_id = %d" % user_id))
    print("    分布: %s" % counts)
    check("订单数 1", orders == 1, "orders=%d order_no 去重=%d" % (orders, order_nos))
    check("余额只扣一次", balance == 1000 - 30, "balance=%d" % balance)
    check("权益 1 行", entitlements == 1, "entitlement=%d" % entitlements)
    check("无 5xx / 线程异常", pick(results, -1, -1) == 0 and not any(s >= 500 for s, _ in results),
          "5xx=%d" % sum(1 for s, _ in results if s >= 500))
    return user_id, chapter_id


def _exchange(token, payload):
    status, body = http("POST", "/api/portal/points/exchange", payload, token=token)
    return status, body.get("code")


def scenario_stock_race():
    print("\n[3] 库存 50 + %d 路不同键兑换（防超卖）" % CONCURRENCY)
    goods_name = "verify-stock-%s" % RUN
    sql("INSERT INTO points_goods(name, type, points_price, stock, status) "
        "VALUES('%s', 'COUPON', 10, 50, 1)" % goods_name)
    goods_id = int(scalar("SELECT id FROM points_goods WHERE name = '%s'" % goods_name))
    username, user_id = register("pv_stock")
    token = login(username, "Verify@123")
    seed_balance(user_id, 5000, "stock")

    results = run_parallel(CONCURRENCY,
                           lambda i: _exchange(token, {"goodsId": goods_id, "idempotencyKey": "stock-%s-%d" % (RUN, i)}))
    counts = tally(results)
    ok = pick(results, 200, 0)
    sold_out = pick(results, 400, 60004)
    stock = int(scalar("SELECT stock FROM points_goods WHERE id = %d" % goods_id))
    balance = int(scalar("SELECT balance FROM reader_points_account WHERE user_id = %d" % user_id))
    orders = int(scalar("SELECT COUNT(*) FROM points_exchange_order WHERE user_id = %d AND goods_id = %d"
                        % (user_id, goods_id)))
    print("    分布: %s" % counts)
    check("成功 50", ok == 50, "成功=%d" % ok)
    check("售罄 50", sold_out == CONCURRENCY - 50, "60004=%d" % sold_out)
    check("库存归零", stock == 0, "stock=%d" % stock)
    check("余额 4500（5000-50×10，未透支）", balance == 5000 - 500, "balance=%d" % balance)
    check("订单 50 张", orders == 50, "orders=%d" % orders)
    check("无 5xx", not any(s >= 500 for s, _ in results), "5xx=%d" % sum(1 for s, _ in results if s >= 500))


def scenario_two_keys_same_target(chapter_id):
    print("\n[4] 同一目标两个不同幂等键并发（续期语义，业务允许 2 单）")
    username, user_id = register("pv_renew")
    token = login(username, "Verify@123")
    seed_balance(user_id, 1000, "renew")
    keys = ["renew-%s-a" % RUN, "renew-%s-b" % RUN]
    payloads = [{"goodsId": 1, "targetId": chapter_id, "idempotencyKey": k} for k in keys]

    results = run_parallel(2, lambda i: _exchange(token, payloads[i]))
    counts = tally(results)
    orders = int(scalar("SELECT COUNT(*) FROM points_exchange_order WHERE user_id = %d" % user_id))
    entitlements = int(scalar("SELECT COUNT(*) FROM reader_entitlement WHERE user_id = %d AND target_type = 'CHAPTER'"
                              " AND target_id = %d" % (user_id, chapter_id)))
    balance = int(scalar("SELECT balance FROM reader_points_account WHERE user_id = %d" % user_id))
    print("    分布: %s" % counts)
    check("无 500", not any(s >= 500 for s, _ in results), "状态=%s" % [s for s, _ in results])
    check("2 笔订单", orders == 2, "orders=%d" % orders)
    check("权益仍 1 行（续期而非新行）", entitlements == 1, "entitlement=%d" % entitlements)
    check("扣 2 次分", balance == 1000 - 60, "balance=%d" % balance)


def main():
    print("积分链路并发验收 | base=%s concurrency=%d run=%s" % (BASE, CONCURRENCY, RUN))
    diffs = scenario_reconcile_clean()
    if diffs:
        print("\n起始状态不干净（存在 %d 条差异），先修数据再跑；本轮数字不可引用。" % len(diffs))
        return 2
    scenario_sign_in()
    _, chapter_id = scenario_same_key()
    scenario_stock_race()
    scenario_two_keys_same_target(chapter_id)

    print("\n================ 汇总 ================")
    if FAILURES:
        print("FAILED %d 项:" % len(FAILURES))
        for item in FAILURES:
            print("  - " + item)
        return 1
    print("全部断言通过（%d 路并发，实例限流已关闭）" % CONCURRENCY)
    return 0


if __name__ == "__main__":
    sys.exit(main())
