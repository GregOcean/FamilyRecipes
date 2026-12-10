package com.familyrecipes.controller;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.common.Result;
import com.familyrecipes.service.CatalogAdminService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** 服务器本地备份：列目录、手动跑一次、下载、删除。管理员专用。 */
@RestController
@RequestMapping("/api/admin/backups")
public class AdminBackupController {
  @Autowired CatalogAdminService admin;

  @Value("${app.backup.dir:/opt/familyrecipes/backups}")
  String backupDir;

  @Value("${app.backup.script:/opt/familyrecipes/scripts/backup-current-server.sh}")
  String scriptPath;

  private Long check(HttpServletRequest r) {
    Long id = (Long) r.getAttribute("userId");
    admin.requireAdmin(id);
    return id;
  }

  private Path dir() {
    return Path.of(backupDir).toAbsolutePath().normalize();
  }

  /** 文件名只允许字母数字与 ._- ，防止路径穿越。 */
  private Path file(String name) {
    if (name == null || !name.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,120}"))
      throw new ApiException(400, "备份文件名不合法");
    Path p = dir().resolve(name).normalize();
    if (!p.startsWith(dir()) || !Files.isRegularFile(p)) throw new ApiException(404, "备份文件不存在");
    return p;
  }

  @GetMapping
  public Result<List<Map<String, Object>>> list(HttpServletRequest r) {
    check(r);
    Path root = dir();
    List<Map<String, Object>> rows = new ArrayList<>();
    if (Files.isDirectory(root)) {
      try (var stream = Files.list(root)) {
        stream.filter(Files::isRegularFile)
            .filter(p -> p.getFileName().toString().matches("(familyrecipes|db)[^/]*\\.(tar\\.gz|sql\\.gz|sha256)"))
            .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
            .forEach(
                p -> {
                  Map<String, Object> row = new LinkedHashMap<>();
                  row.put("name", p.getFileName().toString());
                  try {
                    row.put("bytes", Files.size(p));
                    row.put("modifiedAt", Files.getLastModifiedTime(p).toInstant());
                  } catch (IOException e) {
                    row.put("bytes", 0L);
                    row.put("modifiedAt", null);
                  }
                  rows.add(row);
                });
      } catch (IOException e) {
        throw new ApiException(500, "无法读取备份目录");
      }
    }
    return Result.success(rows);
  }

  @GetMapping("/info")
  public Result<Map<String, Object>> info(HttpServletRequest r) {
    check(r);
    Map<String, Object> info = new LinkedHashMap<>();
    info.put("directory", dir().toString());
    info.put("directoryExists", Files.isDirectory(dir()));
    info.put("script", scriptPath);
    info.put("scriptExists", Files.isRegularFile(Path.of(scriptPath)));
    info.put("now", Instant.now());
    return Result.success(info);
  }

  /** 手动触发一次：数据库导出 + 上传目录打包，与定时任务使用同一份脚本。 */
  @PostMapping
  public Result<Map<String, Object>> run(HttpServletRequest r) {
    check(r);
    Path script = Path.of(scriptPath);
    if (!Files.isRegularFile(script)) throw new ApiException(400, "服务器上还没有备份脚本：" + scriptPath);
    try {
      Process process =
          new ProcessBuilder("bash", script.toString())
              .redirectErrorStream(true)
              .start();
      StringBuilder log = new StringBuilder();
      try (InputStream in = process.getInputStream()) {
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0 && log.length() < 20000) log.append(new String(buf, 0, n));
      }
      boolean finished = process.waitFor(10, TimeUnit.MINUTES);
      if (!finished) {
        process.destroyForcibly();
        throw new ApiException(500, "备份超时，已中断");
      }
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("exitCode", process.exitValue());
      out.put("log", log.toString());
      if (process.exitValue() != 0) throw new ApiException(500, "备份失败：" + tail(log.toString()));
      return Result.success(out);
    } catch (IOException e) {
      throw new ApiException(500, "无法执行备份脚本：" + e.getMessage());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ApiException(500, "备份被中断");
    }
  }

  private String tail(String log) {
    String s = log.strip();
    return s.length() <= 400 ? s : s.substring(s.length() - 400);
  }

  @GetMapping("/{name}/download")
  public ResponseEntity<Resource> download(@PathVariable String name, HttpServletRequest r) {
    check(r);
    Path p = file(name);
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + p.getFileName() + "\"")
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .body(new FileSystemResource(p));
  }

  /** 后台页面只发 GET/POST，这里保留一个等价的删除入口。 */
  @PostMapping("/{name}/delete")
  public Result<Void> deleteByPost(@PathVariable String name, HttpServletRequest r) {
    return delete(name, r);
  }

  @DeleteMapping("/{name}")
  public Result<Void> delete(@PathVariable String name, HttpServletRequest r) {
    check(r);
    try {
      Files.delete(file(name));
    } catch (IOException e) {
      throw new ApiException(500, "删除失败");
    }
    return Result.success(null);
  }
}
