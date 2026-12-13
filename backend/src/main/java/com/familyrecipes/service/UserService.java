package com.familyrecipes.service;

import com.familyrecipes.entity.User;
import com.familyrecipes.mapper.UserMapper;
import com.familyrecipes.mapper.ReminderSettingMapper;
import com.familyrecipes.entity.ReminderSetting;
import com.familyrecipes.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * 用户服务
 */
@Service
public class UserService {
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private ReminderSettingMapper reminderSettingMapper;

    @Autowired
    private JwtUtil jwtUtil;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate db;

    /**
     * 用户注册
     */
    @Autowired private EmailVerificationService emailCodes;
    @Autowired private KitchenService kitchens;
    public User register(String rawEmail, String password, String username, String code) {
        String email = EmailVerificationService.normalize(rawEmail);
        String passwordHash = hashPassword(password);
        return emailCodes.completeRegistration(email, code, () -> createVerifiedUser(email, passwordHash, username));
    }
    private User createVerifiedUser(String email, String passwordHash, String username) {
        // 检查邮箱是否已存在
        User existUser = userMapper.findByEmail(EmailVerificationService.normalize(email));
        if (existUser != null) {
            throw new com.familyrecipes.common.ApiException(400, "邮箱已被注册 / Email is already registered");
        }
        String cleanUsername = username == null ? "" : username.trim();
        if (cleanUsername.isEmpty()) {
            throw new com.familyrecipes.common.ApiException(400, "用户名不能为空 / Username is required");
        }
        if (!userMapper.findByUsername(cleanUsername).isEmpty()) {
            throw new com.familyrecipes.common.ApiException(400, "该昵称已被占用，请换一个 / Username is already taken");
        }

        // 创建用户
        User user = new User();
        user.setEmail(email);
        user.setPassword(passwordHash);
        user.setUsername(cleanUsername);
        try {
            userMapper.insert(user);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new com.familyrecipes.common.ApiException(400, "该昵称或邮箱已被占用，请更换后重试 / Username or email is already taken");
        }

        // 创建默认提醒设置
        ReminderSetting setting = new ReminderSetting();
        setting.setUserId(user.getId());
        setting.setDaysBeforeExpiry(3);
        setting.setEnabled(true);
        setting.setReminderTime(java.time.LocalTime.of(17, 0));
        reminderSettingMapper.insert(setting);

        // Account, membership and initial kitchen commit together with verification consumption.
        kitchens.list(user.getId());

        return user;
    }

    public record LoginResult(String token, User user) {}

    /** 兼容原有调用方，只返回 token。 */
    public String login(String account, String password) {
        return loginForAccount(account, password).token();
    }

    /**
     * 用户登录（支持邮箱或用户名）。用户名并非唯一索引，因此按密码匹配唯一账号。
     */
    public LoginResult loginForAccount(String account, String password) {
        String value = account == null ? "" : account.trim();
        User user = null;
        if (value.contains("@")) {
            User candidate = userMapper.findByEmail(EmailVerificationService.normalize(value));
            if (candidate != null && passwords.matches(password, candidate.getPassword())) user = candidate;
        } else {
            // username 已加唯一索引；仍按密码匹配，兼容迁移前可能残留的同名行。
            for (User candidate : userMapper.findByUsername(value)) {
                if (passwords.matches(password, candidate.getPassword())) {
                    user = candidate;
                    break;
                }
            }
        }
        if (user == null) {
            throw new com.familyrecipes.common.ApiException(401, "账号或密码错误");
        }
        return new LoginResult(jwtUtil.generateToken(user.getId(), user.getEmail()), user);
    }

    /**
     * 获取用户信息
     */
    public User getUserById(Long userId) {
        User user = userMapper.findById(userId);
        if (user != null) {
            user.setPassword(null); // 不返回密码
        }
        return user;
    }

    /**
     * 根据邮箱获取用户
     */
    public User getUserByEmail(String email) {
        return userMapper.findByEmail(EmailVerificationService.normalize(email));
    }

    /**
     * 根据账号（邮箱或用户名）获取用户
     */
    public User getUserByAccount(String account) {
        if (account != null && account.contains("@")) {
            return userMapper.findByEmail(EmailVerificationService.normalize(account));
        }
        var users = userMapper.findByUsername(account == null ? "" : account.trim());
        return users.isEmpty() ? null : users.get(0);
    }

    /**
     * 更新用户信息
     */
    public void updateUser(User user) {
        userMapper.update(user);
    }

    /**
     * 更新当前用户资料：用户名、头像
     */
    @org.springframework.transaction.annotation.Transactional
    public User updateProfile(Long userId, String username, String avatar) {
        User user = userMapper.findById(userId);
        if (user == null) throw new com.familyrecipes.common.ApiException(404, "用户不存在");
        String name = username == null ? "" : username.trim();
        if (name.isEmpty()) throw new com.familyrecipes.common.ApiException(400, "用户名不能为空");
        if (name.length() > 50) throw new com.familyrecipes.common.ApiException(400, "用户名最多50个字符");
        java.util.List<User> sameName = userMapper.findByUsername(name);
        for (User other : sameName) {
            if (other.getId() != null && !other.getId().equals(userId)) {
                throw new com.familyrecipes.common.ApiException(409, "该用户名已被使用");
            }
        }
        String nextAvatar = avatar == null ? null : avatar.trim();
        if (nextAvatar != null && !nextAvatar.isEmpty()
                && !(nextAvatar.startsWith("/") || nextAvatar.startsWith("http://") || nextAvatar.startsWith("https://"))) {
            throw new com.familyrecipes.common.ApiException(400, "头像地址不合法");
        }
        user.setUsername(name);
        if (nextAvatar != null) user.setAvatar(nextAvatar.isEmpty() ? null : nextAvatar);
        userMapper.update(user);
        user.setPassword(null);
        return user;
    }

    /**
     * 修改密码：校验原密码与强度后更新，并把旧 token 全部作废，返回新 token 让当前设备保持登录。
     */
    @org.springframework.transaction.annotation.Transactional
    public String changePassword(Long userId, String oldPassword, String newPassword) {
        User user = userMapper.findById(userId);
        if (user == null) throw new com.familyrecipes.common.ApiException(404, "用户不存在");
        if (oldPassword == null || !passwords.matches(oldPassword, user.getPassword())) {
            throw new com.familyrecipes.common.ApiException(400, "原密码错误");
        }
        PasswordPolicy.validate(newPassword);
        if (passwords.matches(newPassword, user.getPassword())) {
            throw new com.familyrecipes.common.ApiException(400, "新密码不能与原密码相同");
        }
        userMapper.updatePassword(userId, hashPassword(newPassword));
        db.update("INSERT INTO user_auth_version(user_id,version) VALUES(?,1) ON DUPLICATE KEY UPDATE version=version+1",userId);
        jwtUtil.invalidateVersion(userId); // 先清缓存，再签发带新版本号的 token
        return jwtUtil.generateToken(userId, user.getEmail());
    }

    /**
     * 密码哈希：BCrypt；长度与复杂度规则见 {@link PasswordPolicy}（至少 6 位，最多 72 字节）。
     */
    private String hashPassword(String password) {
        PasswordPolicy.validate(password);
        return passwords.encode(password);
    }
}
