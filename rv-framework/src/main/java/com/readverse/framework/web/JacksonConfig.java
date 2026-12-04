package com.readverse.framework.web;

import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Jackson 全局序列化配置。
 * Long 统一序列化为字符串——避免前端 JS Number 精度丢失（雪花 ID 场景的经典坑）；
 * LocalDateTime 统一为 "yyyy-MM-dd HH:mm:ss" 格式，前后端口径一致。
 */
@Configuration
public class JacksonConfig {

    /** 全局时间格式：yyyy-MM-dd HH:mm:ss */
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 注册 Long→String 与 LocalDateTime 的自定义序列化规则。 */
    @Bean
    public Jackson2ObjectMapperBuilderCustomizer jacksonCustomizer() {
        return builder -> {
            // Long（包装与基本类型都覆盖）统一转字符串，防 JS Number 53 位精度丢失
            builder.serializerByType(Long.class, ToStringSerializer.instance);
            builder.serializerByType(Long.TYPE, ToStringSerializer.instance);
            // 时间统一 "yyyy-MM-dd HH:mm:ss"：出入参同格式，前端无需多格式适配
            builder.serializers(new LocalDateTimeSerializer(DATE_TIME));
            builder.deserializers(new LocalDateTimeDeserializer(DATE_TIME));
        };
    }
}
