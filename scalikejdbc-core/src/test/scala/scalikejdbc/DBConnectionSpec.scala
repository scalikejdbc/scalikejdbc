package scalikejdbc

import java.sql.Connection
import java.sql.DatabaseMetaData
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.when
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class DBConnectionSpec extends AnyFlatSpec with Matchers {

  behavior of "DBConnection"

  "#begin" should "simply work with mocked java.sql.Connection objects" in {
    val mockConn = mock(classOf[java.sql.Connection])
    when(mockConn.setAutoCommit(false))
      .thenThrow(new IllegalStateException("Failed to start a transaction"))
    val conn = new DBConnection {
      override protected[this] val settingsProvider: SettingsProvider =
        SettingsProvider.default
      override def conn: Connection = mockConn
    }
    try {
      conn.begin()
      fail()
    } catch {
      case _: IllegalStateException =>
    }
    verify(mockConn, times(1)).getAutoCommit()
    verify(mockConn, times(1)).isReadOnly()
    verify(mockConn, times(1)).isClosed()
    verify(mockConn, times(1)).setReadOnly(false)
  }

  it should "close the resource when an exception is thrown in #begin" in {
    val mockConn = mock(classOf[java.sql.Connection])
    when(mockConn.setAutoCommit(false))
      .thenThrow(new IllegalStateException("Failed to start a transaction"))
    val conn = new DBConnection {
      override protected[this] val settingsProvider: SettingsProvider =
        SettingsProvider.default
      override def conn: Connection = mockConn
    }
    try {
      conn.localTx { implicit session =>
        // supposed to do something here
      }
      fail()
    } catch {
      case _: IllegalStateException =>
    }
    verify(mockConn, times(1)).getAutoCommit()
    verify(mockConn, times(1)).isReadOnly()
    verify(mockConn, times(1)).isClosed()
    verify(mockConn, times(1)).setReadOnly(false)

    // issue #977 Issue with open connection after exception in begin(tx) method
    verify(mockConn, times(1)).close()
  }

  private def connectionWithCatalog(
    productName: String,
    currentCatalog: String
  ): (DBConnection, DatabaseMetaData) = {
    val mockConn = mock(classOf[java.sql.Connection])
    val meta = mock(classOf[DatabaseMetaData])
    when(meta.getDatabaseProductName).thenReturn(productName)
    when(meta.getConnection).thenReturn(mockConn)
    when(mockConn.getCatalog).thenReturn(currentCatalog)
    val conn = new DBConnection {
      override protected[this] val settingsProvider: SettingsProvider =
        SettingsProvider.default
      override def conn: Connection = mockConn
    }
    (conn, meta)
  }

  Seq("MySQL", "MariaDB").foreach { productName =>
    "#getAllColumns" should s"restrict columns to the current database on ${productName}" in {
      val (conn, meta) = connectionWithCatalog(productName, "current_db")
      conn.getAllColumns(meta, null, "foo")
      verify(meta, times(1)).getColumns("current_db", null, "foo", "%")
      verify(meta, never()).getColumns(null, null, "foo", "%")
    }

    it should s"use the given schema as the catalog on ${productName}" in {
      val (conn, meta) = connectionWithCatalog(productName, "current_db")
      conn.getAllColumns(meta, "other_db", "foo")
      verify(meta, times(1)).getColumns("other_db", null, "foo", "%")
    }
  }

  it should "pass the schema as is on other databases" in {
    val (conn, meta) = connectionWithCatalog("PostgreSQL", "current_db")
    conn.getAllColumns(meta, "public", "foo")
    verify(meta, times(1)).getColumns(null, "public", "foo", "%")
  }

}
