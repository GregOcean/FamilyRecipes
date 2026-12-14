package com.familyrecipes.mapper;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;

/**
 * 纯内存烟雾测试：无需连 MySQL，直接在单元测试阶段解析所有 MyBatis @Mapper 注解（含 <script> XML）与 mapper/*.xml，
 * 防止 SQL 片段中混入未转义的 <> 等 XML 非法字符导致线上启动失败。
 */
class MapperParseSmokeTest {

  @Test
  void allAnnotationAndXmlMappersParseCleanly() throws Exception {
    Configuration configuration = new Configuration();
    configuration.setMapUnderscoreToCamelCase(true);

    PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
    for (Resource xml : resolver.getResources("classpath*:mapper/*.xml")) {
      try (InputStream in = xml.getInputStream()) {
        new XMLMapperBuilder(
                in, configuration, xml.toString(), configuration.getSqlFragments())
            .parse();
      }
    }

    CachingMetadataReaderFactory readerFactory = new CachingMetadataReaderFactory(resolver);
    int mapperCount = 0;
    for (Resource clsRes : resolver.getResources("classpath*:com/familyrecipes/mapper/*.class")) {
      String className = readerFactory.getMetadataReader(clsRes).getClassMetadata().getClassName();
      Class<?> clazz = Class.forName(className);
      if (clazz.isInterface() && clazz.isAnnotationPresent(Mapper.class)) {
        mapperCount++;
        if (!configuration.hasMapper(clazz)) {
          configuration.addMapper(clazz);
        }
      }
    }

    assertTrue(mapperCount >= 10);
    assertTrue(configuration.getMappedStatements().size() >= 30);
  }
}
