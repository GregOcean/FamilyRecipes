package com.familyrecipes.integration;
import com.familyrecipes.service.*;
import com.familyrecipes.common.ApiException;
import com.familyrecipes.mapper.MediaMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest @Transactional
@EnabledIfEnvironmentVariable(named="FOUNDATION_DB_TEST",matches="true")
class StapleIntegrationTest {
 @Autowired JdbcTemplate db;@Autowired StapleService service;@Autowired KitchenService kitchens;@Autowired MediaMapper media;@Autowired com.familyrecipes.service.PublicStapleService publicShare;
 long user,kitchen,other,otherKitchen;
 long user(){db.update("INSERT INTO user(email,password,username) VALUES(?,?,?)",UUID.randomUUID()+"@test.example","irrelevant",UUID.randomUUID().toString());return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);}
 @BeforeEach void setup(){user=user();other=user();kitchen=kitchens.list(user).get(0).getId();otherKitchen=kitchens.list(other).get(0).getId();}
 StapleService.Staple create(){return service.save(new StapleService.Staple(null,kitchen,"辣酱","品牌 200g","蒸鱼使用",null,List.of("https://example.com/sauce.jpg"),true),user);}
 @Test void permanentKitchenItemRequiresImagesAndMembership(){
  assertThrows(ApiException.class,()->service.save(new StapleService.Staple(null,kitchen,"酱","","",null,List.of(),true),user));
  var s=create();assertEquals(1,service.list(kitchen,user).size());assertThrows(ApiException.class,()->service.get(s.id(),other));assertThrows(ApiException.class,()->service.list(kitchen,other));
  assertTrue(media.references(s.images().get(0))>0);assertTrue(media.stapleReferences(s.images().get(0),user)>0);assertEquals(0,media.stapleReferences(s.images().get(0),other));
  service.delete(s.id(),user);assertTrue(service.list(kitchen,user).isEmpty());assertThrows(ApiException.class,()->service.get(s.id(),user));
 }
 @Test void publicShareExposesOnlyOwnerVisibleDetails(){
  var s=create();var share=publicShare.share(s.id(),user);
  assertEquals(32,share.token.length());assertTrue(share.path.startsWith("/s/"));
  var view=publicShare.view(share.token);assertEquals(s.name(),view.name);assertEquals(s.brand(),view.brand);assertEquals(s.notes(),view.notes);assertEquals(s.images(),view.images);
  assertNotNull(publicShare.share(s.id(),user).token);assertEquals(share.token,publicShare.share(s.id(),user).token);
  assertThrows(ApiException.class,()->publicShare.share(s.id(),other));
  assertThrows(ApiException.class,()->publicShare.view("not-a-token"));
 }
 @Test void stockRetryDoesNotDuplicateInventoryAndStockRemovalKeepsStaple(){
  var s=create();var f=new com.familyrecipes.entity.FridgeItem();f.setKitchenId(kitchen);f.setIngredientId(db.queryForObject("SELECT MIN(id) FROM ingredient",Long.class));f.setClientMutationId(UUID.randomUUID().toString());f.setAmount("1 bottle");
  var a=service.stock(s.id(),f,user);var b=service.stock(s.id(),f,user);assertEquals(a.getId(),b.getId());
  db.update("DELETE FROM fridge_item WHERE id=?",a.getId());assertEquals(s.id(),service.get(s.id(),user).id());
 }
 @Test void sharedImagesAreReadOnlyAndCanBeCopied(){
  var s=create();long group=db.queryForObject("SELECT group_id FROM kitchen WHERE id=?",Long.class,otherKitchen);
  db.update("INSERT INTO group_member(group_id,user_id,role) VALUES(?,?,'member')",group,user);
  String client=UUID.randomUUID().toString();var m=service.share(s.id(),group,user,client);assertTrue(m.getContent().contains(s.images().get(0)));assertEquals(m.getId(),service.share(s.id(),group,user,client).getId());
  assertFalse(service.get(s.id(),other).editable());assertTrue(media.stapleReferences(s.images().get(0),other)>0);
  assertThrows(ApiException.class,()->service.delete(s.id(),other));assertThrows(ApiException.class,()->service.save(new StapleService.Staple(s.id(),otherKitchen,"bad","","",null,s.images(),true),other));
  var copy=service.copy(s.id(),otherKitchen,other);assertNotEquals(s.id(),copy.id());assertTrue(copy.editable());assertEquals(s.images(),copy.images());
 }
}
