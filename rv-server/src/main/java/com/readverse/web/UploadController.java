package com.readverse.web;

import com.readverse.common.result.R;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.UUID;

/**
 * 封面上传控制器。
 *
 * <p>负责接收管理端上传的书籍封面图片，进行大小、类型校验后保存到本地磁盘，
 * 并返回可供前端拼接访问的相对路径（配合 {@link WebMvcConfig} 的静态资源映射）。
 * 接口路径统一挂载在 {@code /api/admin/upload} 下，仅允许具有新增或编辑书权限的管理员调用。
 */
@Slf4j
@RestController
@RequestMapping("/api/admin/upload")
@RequiredArgsConstructor
public class UploadController {

    /** 上传文件保存的根目录，可通过配置项 {@code rv.upload-path} 覆盖，默认 {@code ./uploads/} */
    @Value("${rv.upload-path:./uploads/}")
    private String uploadPath;

    /** 允许上传的图片扩展名白名单 */
    private static final Set<String> ALLOWED = Set.of("jpg", "jpeg", "png", "webp", "gif");

    /**
     * 上传书籍封面图片。
     *
     * <p>流程：
     * <ol>
     *   <li>校验文件非空，为空返回失败；</li>
     *   <li>校验文件大小不超过 5MB；</li>
     *   <li>从原始文件名提取扩展名并校验其是否在白名单内；</li>
     *   <li>创建存放目录（不存在时自动创建）；</li>
     *   <li>以 UUID 重命名文件避免冲突并落盘；</li>
     *   <li>返回可访问的相对路径 {@code /uploads/xxx.jpg}。</li>
     * </ol>
     *
     * @param file 前端通过 {@code file} 字段上传的图片
     * @return 上传成功返回图片访问路径；失败返回错误提示 {@code R<String>}
     * @throws IOException 文件保存发生 IO 异常时抛出
     */
    @PostMapping("/cover")
    @PreAuthorize("hasAuthority('content:book:add') or hasAuthority('content:book:edit')")
    public R<String> cover(@RequestParam("file") MultipartFile file) throws IOException {
        // 1. 非空校验
        if (file == null || file.isEmpty()) {
            return R.fail(40000, "请选择图片文件");
        }
        // 2. 大小校验：不超过 5MB
        if (file.getSize() > 5 * 1024 * 1024) {
            return R.fail(40000, "图片不能超过 5MB");
        }
        // 3. 提取扩展名并校验类型白名单
        String original = StringUtils.cleanPath(file.getOriginalFilename() == null ? "cover.png" : file.getOriginalFilename());
        String ext = original.contains(".") ? original.substring(original.lastIndexOf('.') + 1).toLowerCase() : "png";
        if (!ALLOWED.contains(ext)) {
            return R.fail(40000, "仅支持 jpg/png/webp/gif 图片");
        }
        // 4. 创建上传目录（不存在时自动创建）
        Path dir = Paths.get(uploadPath).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        // 5. 使用 UUID 重命名文件防止重名冲突，并保存到磁盘
        String filename = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        file.transferTo(dir.resolve(filename).toFile());
        // 6. 返回访问路径
        return R.ok("/uploads/" + filename);
    }
}