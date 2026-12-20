package net.flectone.pulse.persistence.database.dump;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import net.flectone.pulse.exception.DatabaseDumpException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DumpValueConverter")
class DumpValueConverterTest {

    @Test
    @DisplayName("should handle SQL nulls, cross-dialect coercions, 64-bit SQLite integers, and reject invalid inputs")
    void shouldHandleSqlNullsCoercions64BitIntegersAndInvalidValues() throws SQLException {
        // given
        DumpValueConverter converter = new DumpValueConverter();
        ResultSet rs = mock(ResultSet.class);
        long epochMs = 1_700_000_000_000L;

        given(rs.getLong(1)).willReturn(0L);
        given(rs.wasNull()).willReturn(true);

        // when & then
        // ResultSet SQL NULL returns Java null
        assertNull(converter.fromResultSet(rs, 1, Types.BIGINT));

        // given
        // non-null boolean column
        given(rs.getBoolean(2)).willReturn(true);
        given(rs.wasNull()).willReturn(false);

        // when & then
        // boolean, integer, numeric, and text conversions
        assertEquals(Boolean.TRUE, converter.fromResultSet(rs, 2, Types.BOOLEAN));
        assertEquals(Boolean.TRUE, converter.toColumnValue(1, Types.BOOLEAN, "valid"));
        assertEquals(Boolean.FALSE, converter.toColumnValue(0, Types.BIT, "valid"));
        assertEquals(Boolean.TRUE, converter.toColumnValue("TRUE", Types.BOOLEAN, "valid"));
        assertEquals(Boolean.TRUE, converter.toColumnValue("1", Types.BOOLEAN, "valid"));
        assertEquals(Boolean.FALSE, converter.toColumnValue("false", Types.BOOLEAN, "valid"));
        assertThrows(DatabaseDumpException.class, () -> converter.toColumnValue(List.of(), Types.BOOLEAN, "valid"));

        assertEquals(42, converter.toColumnValue("42", Types.INTEGER, "id"));
        assertEquals(epochMs, converter.toColumnValue(epochMs, Types.INTEGER, "date"));
        assertEquals(12.5, converter.toColumnValue("12.5", Types.DOUBLE, "score"));
        assertEquals(1L, converter.toColumnValue(true, Types.BIGINT, "flag"));
        assertThrows(DatabaseDumpException.class, () -> converter.toColumnValue("NaN_text", Types.BIGINT, "time"));

        assertEquals("1", converter.toColumnValue(true, Types.VARCHAR, "setting"));
        assertEquals("0", converter.toColumnValue(false, Types.VARCHAR, "setting"));
        assertNull(converter.toColumnValue(null, Types.VARCHAR, "setting"));
    }
}
