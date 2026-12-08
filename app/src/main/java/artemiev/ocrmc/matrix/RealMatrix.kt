package artemiev.ocrmc.matrix

import android.widget.EditText

class RealMatrix : BaseMatrix {
    lateinit var M: Array<DoubleArray>

    constructor(r: Int, c: Int) {
        Rows = r
        Cols = c
        M = Array(r) { DoubleArray(c) }
    }

    @Throws(Exception::class)
    constructor(t: EditText) {
        Rows = t.lineCount

        val multiLines = t.text.toString()
        val Lines = multiLines.split("\n".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()
        val Elements = Array(Lines.size) { emptyArray<String>() }

        for (i in Lines.indices) {
            Elements[i] = Lines[i].split(" ".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()
            if (Elements[i].size > Cols)
                Cols = Elements[i].size
        }

        //Toast.makeText(getApplicationContext(), String.valueOf(Rows) + ' ' + String.valueOf(Cols), Toast.LENGTH_SHORT).show();

        M = Array(Rows) { DoubleArray(Cols) }

        for (i in 0 until Rows)
            for (j in 0 until Cols) {
                if (j < Elements[i].size)
                    try {
                        M[i][j] = java.lang.Double.parseDouble(Elements[i][j])
                    } catch (e: NumberFormatException) {
                        throw Exception("Malformed element")
                    }
                else
                    throw Exception("Lacking matrix element")
            }
    }

    override fun swapRow(r1: Int, r2: Int) {
        val a = M[r2]
        M[r2] = M[r1]
        M[r1] = a
  /*for i= 0 to Col - 1 do
  M[r1, i]*= -1; //change sign so to not change det  */
    }

    override fun copy(): RealMatrix {
        val R = RealMatrix(Rows, Cols)
        for (i in 0 until Rows)
            System.arraycopy(M[i], 0, R.M[i], 0, Cols)
        return R
    }

    override fun asString(): String {
        var s = ""
        for (i in 0 until Rows) {
            for (j in 0 until Cols)
                s += java.lang.Double.toString(M[i][j]) + ' '

            if (i != Rows - 1)
                s += '\n'
        }
        return s
    }
}
/*

uses
  Classes, SysUtils, Grids;

type
  d2a = array of array of double;

  { tMatrix }

  tMatrix = class
  private
    fCol: word;
    fRow: word;
    M: d2a;
    function getM(i, j: integer): double;
    procedure SetCol(AValue: word);
    procedure setM(i, j: integer; AValue: double);
    procedure SetRow(AValue: word);

  public
    property pM[i, j: integer]: double read getM write setM; default;
    property Col: word read fCol write SetCol;
    property Row: word read fRow write SetRow;

    procedure SwapRow(r1, r2: integer);
    procedure PasteToGrid(G: tStringGrid);
    function Copy: tMatrix;
    procedure Print;

    constructor Create(G: tStringGrid);
    constructor Create(R, C: word);
    destructor Destroy; override;
  end;

function times(a, b: tMatrix): tMatrix;
function sum(a, b: tMatrix): tMatrix;
function det(m: tMatrix): double;
function invert(a: tMatrix): tMatrix;
function transpose(a: tMatrix): tMatrix;

implementation

uses
  util, dialogs, unit1;





{ tMatrix }


procedure tMatrix.Print;
var
  i, j: integer;
begin
  writeln(Row, ' ', Col);
  for i:= 0 to Row - 1 do
  begin
    for j:= 0 to Col - 1 do
      write(M[i, j]:0:2,  ' ');

    writeln;
  end;

  writeln;
end;

procedure tMatrix.SwapRow(r1, r2: integer);
var
  a: array of double;
  //i: integer;
begin
  //writeln('swap start');
 // Print;

  a:= M[r2];
  M[r2]:= M[r1];
  M[r1]:= a;
  {for i:= 0 to Col - 1 do
  M[r1, i]*= -1; //change sign so to not change det  }

  //writeln('swap stop');
  //Print;
end;

procedure tMatrix.PasteToGrid(G: tStringGrid);
var
  i, j: integer;
begin
  if (G.RowCount < fRow) or (G.ColCount < fCol) then
    raise Exception.Create('invalid grid size');

  for i:= 0 to fRow - 1 do
    for j:= 0 to fCol - 1 do
    begin
      if frac(M[i,j]) = 0 then
        G.Cells[j,i]:= strf(integer(trunc(M[i,j]))) //tstringgrid inverted
      else
        G.Cells[j,i]:= strf(M[i,j]);
    end;
end;

function tMatrix.Copy: tMatrix;
var
  i, j: integer;
begin
  Result:= tMatrix.Create(Row, Col);
  for i:= 0 to Row - 1 do
    for j:= 0 to Col - 1 do
      Result[i,j]:= M[i,j]
end;

constructor tMatrix.Create(G: tStringGrid);
var
  i, j, e: integer;
  s: string;
  a: double;
begin
  fRow:= G.RowCount;
  fCol:= G.ColCount;
  setlength(M, fRow, fCol);

  for i:= 0 to fRow - 1 do
    for j:= 0 to fCol - 1 do
    begin
      s:= G.Cells[j,i]; //tstringgrid inverted
      val(s, a, e);
      if e<>0 then
        raise Exception.Create('invalid value' + s);
      M[i,j]:= a;
    end;
end;

constructor tMatrix.Create(R, C: word);
begin
  fRow:= R;
  fCol:= C;
  setlength(M, R, C);
end;

*/
