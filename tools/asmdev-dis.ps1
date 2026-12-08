# Usage (32-bit PowerShell): dis.ps1 <rom> <snesStartHex> <snesEndHex> [M 1=8-bit A] [X 1=8-bit index]
# Calls asmdev's disassembler (spasm.dll: Disassemble(byte* rom, ulong* fileOffset, int followRepSep, char* out), cdecl)
# with its built-in LoROM mapping (set_mapping(0x20)).
param([string]$Rom,[string]$Start,[string]$End,[int]$M=1,[int]$X=1)
$dir = Split-Path -Parent $MyInvocation.MyCommand.Path
$env:PATH = "$dir;$env:PATH"
Add-Type -TypeDefinition @"
using System; using System.Runtime.InteropServices; using System.Text;
public static class Spasm {
  [DllImport("spasm.dll", EntryPoint="@Disassemble`$qpucpulipc", CallingConvention=CallingConvention.Cdecl)]
  public static extern void Disassemble(byte[] rom, ref uint pos, int track, StringBuilder outp);
  [DllImport("spasm.dll", EntryPoint="@set_mapping`$qi", CallingConvention=CallingConvention.Cdecl)] public static extern void set_mapping(int m);
  [DllImport("spasm.dll", EntryPoint="@set_fastrom`$qi", CallingConvention=CallingConvention.Cdecl)] public static extern void set_fastrom(int f);
  [DllImport("spasm.dll", EntryPoint="@set_aflag`$qi", CallingConvention=CallingConvention.Cdecl)] public static extern void set_aflag(int f);
  [DllImport("spasm.dll", EntryPoint="@set_xflag`$qi", CallingConvention=CallingConvention.Cdecl)] public static extern void set_xflag(int f);
}
"@
$bytes = [IO.File]::ReadAllBytes((Resolve-Path $Rom))
$buf = New-Object byte[] ($bytes.Length + 16); [Array]::Copy($bytes, $buf, $bytes.Length)
[Spasm]::set_mapping(0x20); [Spasm]::set_fastrom(0)
[Spasm]::set_aflag($M); [Spasm]::set_xflag($X)
function ToPc([uint32]$s) { (($s -band 0x7F0000) -shr 1) -bor ($s -band 0x7FFF) }
[uint32]$pos = ToPc ([Convert]::ToUInt32($Start,16)); [uint32]$end = ToPc ([Convert]::ToUInt32($End,16))
$sb = New-Object Text.StringBuilder 512
while ($pos -lt $end) { [void]$sb.Clear(); $p0=$pos; [Spasm]::Disassemble($buf, [ref]$pos, 1, $sb); if ($pos -eq $p0) { $pos++ }; $sb.ToString().TrimEnd() }
