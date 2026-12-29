package org.opengroup.osdu.legal.mappers.osm;
import static org.junit.Assert.*;
import java.sql.Timestamp;
import java.util.Collections;
import org.junit.Test;
import org.opengroup.osdu.core.common.model.legal.LegalTag;
import org.opengroup.osdu.core.osm.core.persistence.IdentityTranslator;
public class OsmTypeMapperImplTest {
  @Test public void mapper_preservesLegalTagIdentityAndPersistenceTypes() {
    OsmTypeMapperImpl mapper = new OsmTypeMapperImpl();
    assertEquals(Collections.singletonList("id"), mapper.getKeyFields(LegalTag.class));
    assertEquals("id", mapper.getKeyField(LegalTag.class));
    assertEquals(LegalTag.class, mapper.getType(LegalTag.class, "unknown").getRawType());
    LegalTag tag = new LegalTag();
    tag.setId(17L);
    IdentityTranslator<LegalTag, Key> identity = mapper.getIdentityTranslator(LegalTag.class);
    assertEquals(17L, identity.getExternalize().apply(tag));
    identity.getInternalize().accept(tag, new Key(23L));
    assertEquals(Long.valueOf(23L), tag.getId());
  }
}
