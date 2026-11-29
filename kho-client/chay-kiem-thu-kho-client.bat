@echo off
chcp 65001 >nul
cd /d "%~dp0"

where javac >nul 2>nul
if errorlevel 1 (
    echo Loi: khong tim thay javac. Hay cai JDK 21 va them thu muc bin cua JDK vao PATH.
    pause
    exit /b 1
)

echo Dang bien dich giao dien Java kiem thu kho...
javac -encoding UTF-8 KiemThuKhoSwingClient.java
if errorlevel 1 (
    echo Bien dich that bai. Kiem tra loi javac o phia tren.
    pause
    exit /b 1
)

echo Dang mo chuong trinh kiem thu kho dien may...
java KiemThuKhoSwingClient
