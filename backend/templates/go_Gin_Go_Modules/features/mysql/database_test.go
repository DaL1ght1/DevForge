package main

import "testing"

func TestMysqlDSNFromURL(t *testing.T) {
	dsn, err := mysqlDSN("mysql://app:secret@db:3306/orders")
	if err != nil {
		t.Fatal(err)
	}
	if want := "app:secret@tcp(db:3306)/orders?parseTime=true"; dsn != want {
		t.Fatalf("dsn = %q, want %q", dsn, want)
	}
}
