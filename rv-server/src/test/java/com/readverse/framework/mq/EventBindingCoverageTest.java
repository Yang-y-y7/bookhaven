package com.readverse.framework.mq;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 事件绑定覆盖测试：EventTypes 中声明的每个事件类型，
 * 必须在 RabbitConfig 的 RabbitMQ 拓扑中有对应绑定。
 * 新增事件类型漏绑会在 CI 阶段失败——而非运行时静默丢消息。
 */
class EventBindingCoverageTest {

    @Test
    void everyEventTypeHasRabbitBinding() {
        for (String type : EventTypes.all()) {
            assertThat(RabbitConfig.boundRoutingKeys())
                    .as("事件类型 %s 缺少 RabbitMQ 绑定（routing key: %s）", type, "event." + type.toLowerCase())
                    .contains("event." + type.toLowerCase());
        }
    }
}
