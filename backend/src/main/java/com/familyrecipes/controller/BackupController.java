package com.familyrecipes.controller;

import com.familyrecipes.service.BackupExportService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * 个人数据备份：导出为单文件 HTML，可离线打开、打印或另存 PDF。
 * 仅导出当前登录用户自己的数据，不包含他人隐私内容。
 */
@RestController
@RequestMapping("/api/backup")
public class BackupController {
    @Autowired private BackupExportService export;

    @GetMapping(value = "/export", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> export(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        boolean english = "en".equals(AuthController.requestLanguage(request));
        String html = export.export(userId, english);
        String filename = "family-recipes-backup-" + LocalDate.now() + (english ? "-en" : "-zh") + ".html";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "html", StandardCharsets.UTF_8))
                .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                .header("Cache-Control", "no-store")
                .body(html);
    }
}
