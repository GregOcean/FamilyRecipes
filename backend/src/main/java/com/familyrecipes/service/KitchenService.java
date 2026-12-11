package com.familyrecipes.service;
import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.Kitchen;
import com.familyrecipes.mapper.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
@Service
public class KitchenService {
    @Autowired private KitchenMapper kitchens;
    @Autowired private GroupChatMapper groups;
    @Autowired private UserMapper users;
    static String defaultName(String chinese,String english) {
        var context=org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        String language=context instanceof org.springframework.web.context.request.ServletRequestAttributes servlet
            ? servlet.getRequest().getHeader("Accept-Language") : null;
        return "en".equals(com.familyrecipes.translation.TranslationService.language(language))?english:chinese;
    }
    @Transactional
    public List<Kitchen> list(Long userId) {
        // Serialize first-use initialization across concurrent requests for the same account.
        if (users.lockId(userId) == null) throw new ApiException(404,"用户不存在");
        List<Kitchen> existing = kitchens.list(userId);
        // 老用户的历史默认群可能已经拉过人（迁移时故意没标记成个人空间），
        // 这种情况下补一个只属于自己的空间，老群保持普通家庭群不动。
        if (existing.isEmpty() || groups.countPersonalGroups(userId) == 0)
            createPersonalKitchen(defaultName("私人厨房","Private kitchen"), userId);
        return kitchens.list(userId);
    }
    private Kitchen createPersonalKitchen(String name, Long userId) {
        var group = new com.familyrecipes.model.GroupChat();
        group.setName(defaultName("私人厨房","Private kitchen")); group.setCreatorId(userId); group.setManagerId(userId);
        group.setMemberCount(1); group.setMaxMembers(1); group.setPersonal(true);
        groups.insertGroup(group);
        var member = new com.familyrecipes.model.GroupMember();
        member.setGroupId(group.getId()); member.setUserId(userId);
        member.setRole(com.familyrecipes.model.GroupMember.MemberRole.manager);
        groups.insertGroupMember(member);
        Kitchen kitchen = new Kitchen(); kitchen.setGroupId(group.getId()); kitchen.setName(name.trim());
        kitchens.insert(kitchen);
        return kitchen;
    }
    public Kitchen requireMember(Long id, Long userId) {
        Kitchen k = id == null ? null : kitchens.find(id);
        if (k == null || !groups.isGroupMember(k.getGroupId(),userId))
            throw new ApiException(404,"请先选择可访问的厨房");
        return k;
    }
    private void validate(String name) {
        if(name == null || name.isBlank() || name.trim().length()>100)
            throw new ApiException(400,"厨房名称须为1至100字");
    }
    @Transactional
    public Kitchen create(Long groupId,String name,Long userId) {
        validate(name);
        // An explicit group is optional: a solo user can create their own kitchen directly.
        if (groupId == null) {
            if (users.lockId(userId) == null) throw new ApiException(404,"用户不存在");
            return createPersonalKitchen(name, userId);
        }
        var group=groups.lockById(groupId);
        if(group!=null && Boolean.TRUE.equals(group.getPersonal()))
            throw new ApiException(400,"私人厨房只有一个，不用再新建厨房");
        if(group==null || !userId.equals(group.getManagerId()))
            throw new ApiException(403,"只有群管理员可以管理厨房");
        Kitchen k=new Kitchen();k.setGroupId(groupId);k.setName(name.trim());kitchens.insert(k);return k;
    }
    @Transactional
    public Kitchen rename(Long id,String name,Long userId) {
        validate(name);Kitchen k=requireMember(id,userId);
        var group=groups.lockById(k.getGroupId());
        if(!userId.equals(group.getManagerId())) throw new ApiException(403,"只有群管理员可以管理厨房");
        k.setName(name.trim());kitchens.rename(k);
        // 私人厨房：厨房名就是个人空间（私聊）名，保持两处一致
        if(Boolean.TRUE.equals(group.getPersonal())) groups.renameGroup(k.getGroupId(),k.getName());
        return k;
    }
    /** 个人空间群改名时，把群内厨房名一起改，两处永远一致。 */
    public void renameByGroup(Long groupId,String name) {
        validate(name);kitchens.renameByGroup(groupId,name.trim());
    }
    public void validateReservedFor(Kitchen k, Long userId) {
        if(userId!=null && !groups.isGroupMember(k.getGroupId(),userId))
            throw new ApiException(400,"预留对象须为本群成员");
    }
}
